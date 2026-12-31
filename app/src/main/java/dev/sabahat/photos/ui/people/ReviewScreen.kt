package dev.sabahat.photos.ui.people

import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.FaceCrops
import dev.sabahat.photos.data.FaceQuestion
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.data.PeopleStore
import dev.sabahat.photos.data.PeopleStore.Answer
import dev.sabahat.photos.data.Person
import dev.sabahat.photos.data.PersonQuestion
import dev.sabahat.photos.data.Question
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.grid.HeaderOverlay

/**
 * A few questions at a time about faces the app is not sure of: "Same person?" for two groups, "Is this Sam?" for
 * faces that belong to nobody. An answer is remembered and never asked again.
 */
class ReviewScreen(private val shell: AppShell, private val onChanged: () -> Unit) : Screen(shell.context) {
    private val header = HeaderOverlay(context, "", onPhotos = false, onBack = { shell.pop() })
    private val body = context.column { gravity = Gravity.CENTER }
    private val scroll = ScrollView(context).apply { clipToPadding = false; isFillViewport = true; addView(body, LayoutParams(MATCH, WRAP)) }
    private var round = emptyList<Question>()
    private var at = 0
    private var saving = false
    private var joined = false // somebody got more faces: others may clearly belong to them now

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        addView(scroll, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
        start()
    }

    override fun onRemoved() {
        onChanged()
        if (joined) PeopleScreen.reader.execute { Indexer.people.assign(); post(onChanged) }
    }

    private fun start() = PeopleScreen.reader.execute {
        val some = Indexer.people.round()
        post { round = some; at = 0; ask() }
    }

    /** The next question that still makes sense: an answer can settle others. */
    private fun ask() = PeopleScreen.reader.execute {
        val people = Indexer.people.people().associateBy { it.id }
        var show: (() -> Unit)? = null
        while (show == null && at < round.size) {
            when (val q = round[at]) {
                is PersonQuestion -> Indexer.people.questions().firstOrNull { it.id == q.id && it.a in people && it.b in people }
                    ?.let { now -> show = { same(now, people.getValue(now.a), people.getValue(now.b)) } }
                is FaceQuestion -> people[q.person]?.let { p -> show = { isThis(q, p) } }
            }
            if (show == null) at++
        }
        val more = show == null && Indexer.people.round().isNotEmpty()
        post { saving = false; body.removeAllViews(); scroll.scrollTo(0, 0); show?.invoke() ?: finished(more) }
    }

    private fun answered(yes: Boolean, save: () -> Unit) {
        if (saving) return // a second tap on the same question
        saving = true
        joined = joined || yes
        at++
        PeopleScreen.reader.execute { save(); post(::ask) }
    }

    private fun title(text: String) {
        header.setTitle(text)
        header.setSubtitle(context.getString(R.string.question_of, at + 1, round.size))
    }

    private fun photos(p: Person) = resources.getQuantityString(R.plurals.photo_count, p.count, p.count)

    /** A face alone can be hard to judge: tap for all their photos. */
    private fun open(p: Person) = shell.push(PersonScreen(shell, p) {})

    private fun same(q: PersonQuestion, a: Person, b: Person) {
        title(context.getString(R.string.same_person))
        fun face(p: Person) = context.column {
            addView(SquareFace(context).apply { p.cover?.let { FaceCrops.into(this, it) } }, lp(MATCH, WRAP))
            addView(context.label(context.nameOf(p), 15, bold = true).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP, top = 8))
            addView(context.secondary(photos(p)).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
            asButton()
            setOnClickListener { open(p) }
        }
        body.addView(context.row {
            addView(face(a), lp(0, WRAP, 1f, end = 6))
            addView(face(b), lp(0, WRAP, 1f, start = 6))
        }, body.lp(MATCH, WRAP))
        fun answer(with: Answer) = answered(with == Answer.SAME) { Indexer.people.answer(q, with) }
        buttons(R.string.no, context.getString(R.string.yes), { answer(Answer.DIFFERENT) }, { answer(Answer.SAME) }, { answer(Answer.UNSURE) })
    }

    private fun isThis(q: FaceQuestion, p: Person) {
        val several = q.faces.size > 1
        title(context.getString(if (several) R.string.are_these else R.string.is_this, context.nameOf(p)))
        body.addView(context.personLine(p.cover, context.nameOf(p), photos(p)) { open(p) }, body.lp(MATCH, WRAP))
        val chosen = q.faces.toMutableSet()
        fun answer(yes: Collection<PeopleStore.Seen>, rest: Answer) = answered(yes.isNotEmpty()) { Indexer.people.answer(q, yes, rest) }
        fun photo(s: PeopleStore.Seen) = shell.openViewer(longArrayOf(s.face.photo), 0, outline = { s.face })
        if (!several) {
            body.addView(SquareFace(context).apply {
                FaceCrops.into(this, q.faces[0].face)
                asButton()
                setOnClickListener { photo(q.faces[0]) }
            }, body.lp(220, 220, top = 12))
            buttons(R.string.no, context.getString(R.string.yes), { answer(emptyList(), Answer.DIFFERENT) }, { answer(chosen, Answer.DIFFERENT) }, { answer(emptyList(), Answer.UNSURE) })
            return
        }
        body.addView(context.secondary(context.getString(R.string.are_these_about), 15).apply { gravity = Gravity.CENTER }, body.lp(MATCH, WRAP, start = 4, end = 4, top = 4, bottom = 12))
        lateinit var yes: android.widget.TextView
        fun label() {
            yes.text = if (chosen.size == q.faces.size) context.getString(R.string.yes_all) else resources.getQuantityString(R.plurals.yes_faces, chosen.size, chosen.size)
            yes.isEnabled = chosen.isNotEmpty()
            yes.alpha = if (yes.isEnabled) 1f else 0.4f
        }
        body.faceGrid(q.faces, if (q.faces.size == 2 || q.faces.size == 4) 2 else 3, chosen, ::photo) { label() }
        yes = buttons(R.string.none_of_them, context.getString(R.string.yes_all), { answer(emptyList(), Answer.DIFFERENT) }, { answer(chosen, Answer.DIFFERENT) }, { answer(emptyList(), Answer.UNSURE) })
    }

    /** No and yes side by side, "Not sure" below. Returns the yes. */
    private fun buttons(no: Int, yes: String, onNo: () -> Unit, onYes: () -> Unit, onUnsure: () -> Unit): android.widget.TextView {
        val button = context.button(yes, onClick = onYes)
        body.addView(context.row {
            addView(context.button(context.getString(no), primary = false, onClick = onNo), lp(0, WRAP, 1f, end = 6))
            addView(button, lp(0, WRAP, 1f, start = 6))
        }, body.lp(MATCH, WRAP, top = 24))
        body.addView(context.button(context.getString(R.string.not_sure), primary = false, onClick = onUnsure).apply { background = context.ripple(null) }, body.lp(WRAP, WRAP, top = 8))
        return button
    }

    private fun finished(more: Boolean) {
        PeopleScreen.putAway(shell, PeopleScreen.AFTER_ROUND_MS)
        header.setTitle("")
        header.setSubtitle("")
        body.addView(context.icon(R.drawable.ic_check), body.lp(48, 48))
        body.addView(context.label(context.getString(if (more) R.string.enough_for_now else R.string.all_done), 20, bold = true), body.lp(WRAP, WRAP, top = 8, bottom = 24))
        body.addView(context.button(context.getString(R.string.back_to_people)) { shell.pop() })
        if (more) body.addView(context.button(context.getString(R.string.more_questions), primary = false) { start() }.apply { background = context.ripple(null) }, body.lp(WRAP, WRAP, top = 8))
    }

    override fun onInsets(top: Int, bottom: Int) {
        header.setTopInset(top)
        scroll.setPadding(dp(16), top + dp(HeaderOverlay.CONTENT_DP), dp(16), bottom + dp(16))
    }
}

/** Faces to choose from: [chosen] ones are bright, a tap changes that. */
fun LinearLayout.faceGrid(
    faces: List<PeopleStore.Seen>, perRow: Int, chosen: MutableSet<PeopleStore.Seen>, onHold: ((PeopleStore.Seen) -> Unit)? = null, onChange: () -> Unit,
) = faces.chunked(perRow).forEach { some ->
    addView(context.row {
        some.forEach { s ->
            addView(SquareFace(context).apply {
                isSelected = s in chosen
                FaceCrops.into(this, s.face)
                setOnClickListener {
                    if (!chosen.remove(s)) chosen += s
                    isSelected = s in chosen
                    alpha = if (isSelected) 1f else 0.3f
                    onChange()
                }
                if (onHold != null) setOnLongClickListener { onHold(s); true }
            }, lp(0, WRAP, 1f, start = 4, end = 4))
        }
        repeat(perRow - some.size) { addView(View(context), lp(0, 1, 1f, start = 4, end = 4)) }
    }, lp(MATCH, WRAP, bottom = 8))
}

class SquareFace(context: android.content.Context) : ImageView(context) {
    init {
        scaleType = ScaleType.CENTER_CROP
        clipRound(12)
        setBackgroundColor(context.getColor(R.color.surface))
        contentDescription = context.getString(R.string.face_to_compare)
    }
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}
