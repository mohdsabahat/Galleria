package dev.sabahat.photos.ui.people

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import dev.sabahat.photos.R
import dev.sabahat.photos.ml.FaceModel
import dev.sabahat.photos.data.FaceCrops
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.data.Person
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.grid.HeaderOverlay
import dev.sabahat.photos.ui.settings.SettingsScreen
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** People tab: bubbles or small cards (remembered), the review card, and the opt-in page when grouping is off. */
class PeopleScreen(private val shell: AppShell) : Screen(shell.context) {
    private val header = HeaderOverlay(context, context.getString(R.string.people), onPhotos = false)
    private val body = context.column {}
    private val scroll = ScrollView(context).apply { clipToPadding = false; isFillViewport = true; addView(body, LayoutParams(MATCH, WRAP)) }
    private val map = PanView(context)
    private val questions: View
    private val questionCount = context.label("", 15, bold = true)
    private val questionAbout = context.secondary("")
    private val questionEnd = context.icon(R.drawable.ic_chevron, context.getColor(R.color.text_secondary))
    private val questionAway = context.iconButton(R.drawable.ic_close, context.getString(R.string.later), context.getColor(R.color.text_secondary)) {
        putAway(shell, PUT_AWAY_MS)
        shell.toast(R.string.questions_later)
        fill()
    }
    private var asking = false // there are questions, even while the card is put away
    private var missing = false // a model is not there: an update brought a new one, or it was deleted
    private val switch: View
    private val find: View
    private val more: View
    private var bubbles = shell.prefs.getBoolean("people_bubbles", true)

    init {
        setBackgroundColor(context.getColor(R.color.background))
        addView(scroll, LayoutParams(MATCH, MATCH))
        addView(map, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
        switch = header.addAction(R.drawable.ic_cards, context.getString(R.string.show_as_grid)) {
            bubbles = !bubbles
            shell.prefs.edit().putBoolean("people_bubbles", bubbles).apply()
            fill()
        }
        find = header.addAction(R.drawable.ic_search, context.getString(R.string.find_person)) { shell.push(PeopleSearch(shell) { fill() }) }
        lateinit var more: View
        more = header.addAction(R.drawable.ic_more, context.getString(R.string.more)) { openMenu(more) }
        this.more = more
        header.addAction(R.drawable.ic_settings, context.getString(R.string.settings)) { shell.push(SettingsScreen(shell)) }
        questions = questionCard()
        addView(questions, fp(MATCH, WRAP, start = 16, end = 16))
        Indexer.peopleListener = { fill() }
        fill()
    }

    override fun onTrashChanged(restored: Long?) = fill()

    /**
     * Rebuild; also called after the grouping switch, a person's name or the grouping itself changed. The index is
     * read off the main thread: with thousands of faces that takes long enough to drop frames.
     */
    fun fill() {
        val asked = ++latest
        if (!shell.prefs.getBoolean(PREF_GROUPING, false)) { show(false, emptyList(), 0); return }
        reader.execute {
            val people = Indexer.people.people()
            val questions = Indexer.people.round().size
            post { if (asked == latest) show(true, people, questions) }
        }
    }

    private var latest = 0

    private fun show(on: Boolean, people: List<Person>, questionsLeft: Int) {
        body.removeAllViews()
        map.removeAllViews()
        switch.visibility = if (on) View.VISIBLE else View.GONE
        find.visibility = if (on && people.isNotEmpty()) View.VISIBLE else View.GONE
        map.visibility = if (on && bubbles) View.VISIBLE else View.GONE
        scroll.visibility = if (on && bubbles) View.GONE else View.VISIBLE
        more.visibility = if (on) View.VISIBLE else View.GONE
        asking = questionsLeft > 0
        val away = System.currentTimeMillis() < shell.prefs.getLong(PREF_QUESTIONS_FROM, 0)
        missing = on && !FaceModel.ready(context)
        questionCount.text = if (missing) context.getString(R.string.better_faces) else resources.getQuantityString(R.plurals.quick_questions, questionsLeft, questionsLeft)
        questionAbout.setText(if (missing) R.string.better_faces_about else R.string.quick_questions_about)
        questions.visibility = if (missing || on && asking && !away) View.VISIBLE else View.GONE
        questionEnd.visibility = if (missing) View.VISIBLE else View.GONE
        questionAway.visibility = if (missing) View.GONE else View.VISIBLE
        placeInsets()
        header.setSubtitle(if (people.isEmpty()) "" else resources.getQuantityString(R.plurals.people_count, people.size, people.size))
        if (!on) { fillOptIn(); return }
        if (people.isEmpty()) {
            map.visibility = View.GONE
            scroll.visibility = View.VISIBLE
            switch.visibility = View.GONE
            body.addView(context.secondary(context.getString(R.string.no_people_yet), 15).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(48), dp(32), 0) }, body.lp(MATCH, WRAP))
            return
        }
        (switch as ImageView).setImageResource(if (bubbles) R.drawable.ic_cards else R.drawable.ic_bubbles)
        switch.contentDescription = context.getString(if (bubbles) R.string.show_as_grid else R.string.show_as_bubbles)

        // The cloud holds the most photographed (and everybody with a name); the grid holds everybody.
        if (bubbles) map.addView(BubbleCloud(shell, people.filterIndexed { i, p -> i < IN_CLOUD || p.name.isNotEmpty() }, map, ::open))
        else fillCards(people)
    }

    /** Floats over the bubbles and cards. */
    private fun questionCard() = context.row {
        background = context.ripple(context.rounded(context.getColor(R.color.surface), 16), 16)
        setPadding(dp(16), dp(10), dp(8), dp(10))
        minimumHeight = dp(64)
        addView(context.column {
            addView(questionCount)
            addView(questionAbout)
        }, lp(0, WRAP, 1f))
        addView(questionEnd)
        addView(questionAway, lp(48, 48))
        asButton()
        setOnClickListener {
            if (!missing) { review(); return@setOnClickListener }
            isEnabled = false
            questionAbout.setText(R.string.downloading)
            shell.downloadModels { isEnabled = true; fill() }
        }
    }

    private fun review() = shell.push(ReviewScreen(shell) { fill() })

    private fun openMenu(button: View) = shell.push(GlassMenu(shell, button, listOfNotNull(
        MenuItem(R.drawable.ic_check, context.getString(R.string.quick_questions_menu), run = ::review).takeIf { asking && !missing },
        MenuItem(R.drawable.ic_face, context.getString(R.string.unknown_faces)) { shell.push(UnknownScreen(shell) { fill() }) },
        MenuItem(R.drawable.ic_restore, context.getString(R.string.match_again), run = ::matchAgain).takeIf { !missing },
    ), context.isNight))

    private fun matchAgain() = shell.push(Sheet(shell, context.getString(R.string.match_again)) { sheet ->
        addView(context.secondary(context.getString(R.string.match_again_about), 15), lp(MATCH, WRAP, start = 20, end = 20))
        addView(context.button(context.getString(R.string.start)) {
            shell.close(sheet)
            shell.toast(if (Indexer.paused) R.string.match_paused else R.string.match_started)
            reader.execute { Indexer.matchAgain() }
        }, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
    })

    private fun open(p: Person) = shell.push(PersonScreen(shell, p) { fill() })

    private fun fillCards(people: List<Person>) {
        val perRow = max(3, resources.configuration.screenWidthDp / 140)
        people.chunked(perRow).forEach { rowPeople ->
            body.addView(LinearLayout(context).apply {
                rowPeople.forEach { p ->
                    addView(context.column {
                        background = context.ripple(null, 12)
                        val photo = ImageView(context).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            setBackgroundColor(context.getColor(R.color.surface))
                            clipRound(12)
                            p.cover?.let { FaceCrops.into(this, it) }
                        }
                        addView(photo, lp(MATCH, 140))
                        addView(context.label(context.nameOf(p), 14, bold = true).singleLine(), lp(WRAP, WRAP, top = 6))
                        addView(context.secondary(resources.getQuantityString(R.plurals.photo_count, p.count, p.count)).singleLine())
                        contentDescription = context.getString(R.string.name_and_count, context.nameOf(p), resources.getQuantityString(R.plurals.photo_count, p.count, p.count))
                        asButton()
                        setOnClickListener { open(p) }
                    }, lp(0, WRAP, 1f, start = 4, end = 4))
                }
                repeat(perRow - rowPeople.size) { addView(View(context), lp(0, 1, 1f, start = 4, end = 4)) }
            }, body.lp(MATCH, WRAP, start = 12, end = 12, bottom = 16))
        }
    }

    private fun fillOptIn() {
        body.addView(context.column {
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(48), dp(32), dp(48))
            addView(context.icon(R.drawable.ic_people), lp(48, 48))
            addView(context.label(context.getString(R.string.group_by_face), 20, bold = true).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP, top = 12))
            addView(context.secondary(context.getString(R.string.group_by_face_about), 15).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP, top = 8, bottom = 24))
            val missing = !FaceModel.ready(context)
            lateinit var button: TextView
            button = context.button(context.getString(if (missing) R.string.download_and_turn_on else R.string.turn_on)) {
                button.isEnabled = false
                if (missing) button.setText(R.string.downloading)
                shell.turnOnFaces { ok -> if (!ok) fill() }
            }
            addView(button)
            if (missing) addView(context.secondary(context.getString(R.string.needs_download), 13), lp(WRAP, WRAP, top = 12))
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    private var top = 0
    private var bottom = 0

    override fun contentBottom() = if (map.visibility == View.VISIBLE) (map.getChildAt(0)?.height ?: 0) - map.scrollY.toFloat() else scroll.contentBottom()

    override fun onInsets(top: Int, bottom: Int) {
        this.top = top
        this.bottom = bottom
        placeInsets()
    }

    private fun placeInsets() {
        val card = if (questions.visibility == View.VISIBLE) dp(80) else 0
        val headerBottom = top + dp(HeaderOverlay.CONTENT_DP)
        header.setTopInset(top, card)
        (questions.layoutParams as LayoutParams).topMargin = headerBottom + dp(4)
        scroll.setPadding(0, headerBottom + card, 0, bottom + dp(8))
        val mapTop = headerBottom + card
        val mapBottom = bottom + dp(8)
        if (map.insetTop != mapTop || map.insetBottom != mapBottom) {
            map.insetTop = mapTop
            map.insetBottom = mapBottom
            map.recentre() // otherwise stay where the owner left it
        }
        requestLayout()
    }

    companion object {
        /** Reading and changing people, one thing after the other, off the main thread. */
        val reader = Executors.newSingleThreadExecutor()
        private const val PREF_QUESTIONS_FROM = "questions_from"
        private const val PUT_AWAY_MS = 3 * 24 * 3600_000L
        const val AFTER_ROUND_MS = 20 * 3600_000L

        /** The question card stays away for [ms]; the menu still opens the questions. */
        fun putAway(shell: AppShell, ms: Long) = shell.prefs.edit().putLong(PREF_QUESTIONS_FROM, System.currentTimeMillis() + ms).apply()
        const val PREF_GROUPING = "face_grouping"
        private const val IN_CLOUD = 40
    }
}

/**
 * Packed circles. Size = how many photos (diameter grows with the square root of the count). Distance from the
 * middle = how close the person is to the owner: "Me" in the centre, then family, friends, everybody else. Without
 * a "Me" the most photographed person is in the centre.
 * As wide as the screen when everybody fits on it. Otherwise wider as well as higher, in the shape of the screen,
 * so nobody is far from the middle; [frame] then lets it be dragged in every direction.
 * Behind the people: a soft light around the centre and a scatter of fine dots.
 */
class BubbleCloud(shell: AppShell, everybody: List<Person>, private val frame: PanView, onOpen: (Person) -> Unit) : ViewGroup(shell.context) {
    private class Spot(val x: Float, val y: Float, val r: Float)

    private val people = everybody.sortedWith(compareBy<Person> { closeness(it.relation) }.thenByDescending { it.count })
    private fun labelH(i: Int) = dp(if (i == 0) 38 else 20) // the central person also shows the count
    private val ink = context.getColor(R.color.text)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = ink }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var spots = emptyList<Spot>()
    private val biggest = people.maxOf { it.count }

    init {
        setWillNotDraw(false)
        people.forEachIndexed { i, p ->
            val size = diameter(p).toInt()
            addView(FrameLayout(context).apply {
                addView(ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(context.getColor(R.color.surface))
                    clipCircle()
                    foreground = context.ripple(null, 90)
                    p.cover?.let { FaceCrops.into(this, it) }
                }, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
                addView(context.column {
                    addView(context.label(context.nameOf(p), if (i == 0) 15 else 13, bold = true).singleLine().apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
                    if (i == 0) addView(context.secondary(resources.getQuantityString(R.plurals.photo_count, p.count, p.count), 12).singleLine().apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
                }, FrameLayout.LayoutParams(MATCH, labelH(i), Gravity.BOTTOM))
                contentDescription = context.getString(R.string.name_and_count, context.nameOf(p), resources.getQuantityString(R.plurals.photo_count, p.count, p.count))
                asButton()
                setOnClickListener { onOpen(p) }
            })
        }
    }

    private fun diameter(p: Person) = dp(168) * sqrt(p.count / biggest.toFloat()).coerceAtLeast(64f / 168f)

    /**
     * Walk outwards on a spiral until the circle fits between the ones already placed. Everybody starts in another
     * direction, so the cloud grows evenly and nobody lines up; a less close group starts further out, so it
     * cannot slip into a gap next to the centre.
     */
    private fun pack(width: Int): List<Spot> {
        val placed = ArrayList<Spot>()
        val gap = dp(6)
        var group = 0
        var from = 0f                    // where the current group starts
        val distances = ArrayList<Float>() // of the current group
        for ((i, p) in people.withIndex()) {
            val g = closeness(p.relation)
            if (g != group) { group = g; if (distances.isNotEmpty()) from = distances.average().toFloat(); distances.clear() }
            val start = i * 2.4f // golden angle
            val r = diameter(p) / 2 + labelH(i) / 2f + gap // room for the name underneath
            var angle = 0f
            while (true) {
                val dist = from + angle * dp(2)
                val x = cos(start + angle) * dist
                val y = sin(start + angle) * dist
                val fits = x - r >= -width / 2f && x + r <= width / 2f
                if (fits && placed.none { hypot(it.x - x, it.y - y) < it.r + r }) { placed += Spot(x, y, r); distances += dist; break }
                angle += 0.12f
                if (angle > 400f) { placed += Spot(0f, (placed.maxOfOrNull { it.y + it.r } ?: 0f) + r, r); break }
            }
        }
        val top = placed.minOf { it.y - it.r }
        return placed.map { Spot(it.x + width / 2f, it.y - top, it.r) }
    }

    private var packedFor = 0L

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val screenW = frame.measuredWidth
        val screenH = (frame.measuredHeight - frame.insetTop - frame.insetBottom).coerceAtLeast(dp(200))
        if (screenW == 0) { setMeasuredDimension(0, 0); return }
        val key = screenW.toLong() shl 32 or screenH.toLong()
        if (key != packedFor) {
            packedFor = key
            glow.shader = null
            packedW = screenW
            spots = pack(packedW)
            while (packedH() > screenH * (packedW / screenW.toFloat()) && packedW < screenW * 4) {
                packedW = packedW * 5 / 4
                spots = pack(packedW)
            }
        }
        for (i in 0 until childCount) {
            val d = diameter(people[i]).toInt()
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(max(d, dp(88)), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(d + labelH(i), MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(packedW, max(packedH(), 1))
    }

    private var packedW = 0
    private fun packedH() = ceil(spots.maxOf { it.y + it.r }).toInt()

    override fun onDraw(c: Canvas) {
        val me = spots.firstOrNull() ?: return
        val cx = me.x
        val cy = me.y - labelH(0) / 2f
        val inner = diameter(people[0]) / 2
        if (glow.shader == null) glow.shader = RadialGradient(cx, cy, inner * 3.2f, intArrayOf(ink and 0xFFFFFF or 0x2A000000, ink and 0xFFFFFF or 0x0E000000, ink and 0xFFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, inner * 3.2f, glow)
        val random = Random(3) // the same dots at every draw
        repeat((width.toLong() * height / dp(46) / dp(46)).toInt()) {
            val x = random.nextFloat() * width
            val y = random.nextFloat() * height
            val size = random.nextFloat()
            val r = dp(0.8f + 1.6f * size * size).toFloat()
            dot.alpha = 0x28 + (random.nextFloat() * 0x50).toInt()
            if (spots.none { hypot(it.x - x, it.y - y) < it.r + r }) c.drawCircle(x, y, r, dot)
        }
        for (i in spots.indices) { // a ring just outside each photo, stronger around the central one
            line.strokeWidth = dp(if (i == 0) 2 else 1).toFloat()
            line.alpha = if (i == 0) 0xFF else 0x50
            c.drawCircle(spots[i].x, spots[i].y - labelH(i) / 2f, diameter(people[i]) / 2 + dp(if (i == 0) 4 else 2), line)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in spots.indices) {
            val c = getChildAt(i)
            val x = (spots[i].x - c.measuredWidth / 2f).toInt()
            val y = (spots[i].y - c.measuredHeight / 2f).toInt()
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }

    private companion object {
        /** 0 = the owner, 1 = close family, 2 = friends, 3 = everybody else and people without a relation. */
        fun closeness(relation: String?) = when (relation) {
            "Me" -> 0
            "Partner", "Child", "Father", "Mother", "Sister", "Brother" -> 1
            "Friend" -> 2
            else -> 3
        }
    }
}
