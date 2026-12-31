package dev.sabahat.photos.ui.people

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.FaceCrops
import dev.sabahat.photos.data.FaceRef
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.data.PeopleStore
import dev.sabahat.photos.data.Person
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.grid.HeaderOverlay

/** The name, or "Unnamed". */
fun Context.nameOf(p: Person): String = p.name.ifEmpty { getString(R.string.unnamed) }

/**
 * One person: all their photos, with chips for how many people are in the picture. Hold a photo to select (and glide
 * on for more), then move it to the right person, say it is not this one, or use it as their picture.
 */
class PersonScreen(shell: AppShell, private var person: Person, private val onChanged: () -> Unit) :
    PhotoListScreen(shell, shell.context.nameOf(person), "", person.ids) {

    private var filter = 0
    private val chipHost = FrameLayout(context)
    private val cover = context.button(context.getString(R.string.use_as_cover), primary = false) { useAsCover() }
    private val bar = context.column {
        isClickable = true
        visibility = View.GONE
        setBackgroundColor(context.getColor(R.color.background))
    }
    private var faces = emptyMap<Long, FaceRef>()
    private var counts = emptyMap<Long, Int>()
    private var closeUps = false
    private var visible = person.ids.size // photos not in the trash

    init {
        // The face the app means, in place of each photo: the way to see who is who before moving.
        lateinit var switch: ImageView
        switch = header.addAction(R.drawable.ic_face, context.getString(R.string.show_faces)) {
            closeUps = !closeUps
            switch.isSelected = closeUps
            switch.setImageResource(if (closeUps) R.drawable.ic_library else R.drawable.ic_face)
            switch.contentDescription = context.getString(if (closeUps) R.string.show_photos else R.string.show_faces)
            refill()
        } as ImageView
        outline = { id -> faces[id]?.takeIf { (counts[id] ?: 1) > 1 } } // alone in the photo needs no pointing out
        header.addAction(R.drawable.ic_edit, context.getString(R.string.name_and_relation)) { edit() }
        chips = chipHost
        bar.addView(context.row {
            addView(context.button(context.getString(R.string.delete), primary = false) { delete() }.apply { setTextColor(context.getColor(R.color.delete)) }, lp(0, WRAP, 1f))
            addView(cover, lp(0, WRAP, 1f, start = 12))
        }, bar.lp(MATCH, WRAP, bottom = 8))
        bar.addView(context.row {
            addView(context.button(context.getString(R.string.not_this_person), primary = false) { move(PeopleStore.NOBODY) }, lp(0, WRAP, 1f, end = 6))
            addView(context.button(context.getString(R.string.move_to)) { pickPerson() }, lp(0, WRAP, 1f, start = 6))
        }, bar.lp(MATCH, WRAP))
        addView(bar, LayoutParams(MATCH, WRAP, Gravity.BOTTOM))

        fill()
    }

    /** The chips and the heading, from what the index says now. Everybody in a picture counts, named or not. */
    private fun fill() {
        counts = Indexer.people.facesPerPhoto(person.id)
        faces = Indexer.people.faceOf(person.id)
        tileFace = if (closeUps) faces::get else null
        val all = person.ids.filterNot(shell::isTrashed).toLongArray()
        visible = all.size
        val groups = resources.getStringArray(R.array.person_filters).mapIndexed { i, name ->
            Triple(i, name, if (i == 0) all else all.filter { id ->
                val n = counts[id] ?: 1
                if (i == 4) n >= 4 else n == i
            }.toLongArray())
        }.filter { it.third.isNotEmpty() } // a chip without photos is left out
        if (groups.none { it.first == filter }) filter = 0
        val views = ArrayList<TextView>()
        groups.forEach { (i, name, ids) ->
            views += context.chip(context.getString(R.string.filter_chip, name, ids.size), i == filter) {
                filter = i
                views.forEachIndexed { n, v -> v.setChipSelected(groups[n].first == i) }
                selection.clear()
                show(ids)
                marks()
            }
        }
        chipHost.removeAllViews()
        chipHost.addView(context.chipRow(views))
        show(groups.first { it.first == filter }.third)
        marks()
    }

    /** [fill] again, staying at the same place in the grid. */
    private fun refill() {
        val place = rv.layoutManager?.onSaveInstanceState()
        fill()
        rv.layoutManager?.onRestoreInstanceState(place)
    }

    override fun onTrashChanged(restored: Long?) {
        if (person.ids.all(shell::isTrashed)) shell.close(this) else refill()
    }

    private fun delete() = shell.delete(selection.ids.take(TrashScreen.MAX_AT_ONCE)) { selection.clear() }

    override fun onSelection() = marks()

    private fun marks() {
        selection.mark(rv)
        bar.visibility = if (selection.active) View.VISIBLE else View.GONE
        cover.visibility = if (selection.size == 1) View.VISIBLE else View.GONE
        makeRoom(140)
        header.setTitle(context.nameOf(person))
        header.setSubtitle(
            if (selection.active) context.getString(R.string.selected_count, selection.size)
            else listOfNotNull(person.relation, resources.getQuantityString(R.plurals.photo_count, visible, visible)).joinToString(" · "),
        )
    }

    override fun onInsets(top: Int, bottom: Int) {
        super.onInsets(top, bottom)
        bar.setPadding(dp(16), dp(12), dp(16), bottom + dp(12))
    }

    private fun useAsCover() {
        Indexer.people.cover(person.id, selection.ids.first())
        selection.clear()
        marks()
        onChanged()
        shell.toast(R.string.cover_changed)
    }

    private fun move(to: Int) {
        val from = person.id
        val moving = Indexer.people.facesIn(from, selection.ids)
        if (moving.isEmpty()) return
        val target = Indexer.people.move(from, moving, to)
        selection.clear()
        val alike = Indexer.people.lookAlikes(from, moving)
        reload()
        if (alike.isNotEmpty()) offer(from, target, alike) else shell.toast(R.string.moved)
    }

    /** After a change: what is left of this person, or back to where we came from. */
    private fun reload() {
        onChanged()
        val left = Indexer.people.people().firstOrNull { it.id == person.id }
        if (left == null) { shell.close(this); return }
        person = left
        fill()
    }

    private fun pickPerson() = shell.pickPerson(person.id, ::move)

    /** "These look like the ones you moved": all chosen at first, tap one to leave it. */
    private fun offer(from: Int, target: Int, alike: List<PeopleStore.Seen>) = shell.push(Sheet(shell, context.getString(R.string.look_alike_title)) { sheet ->
        val chosen = alike.toMutableSet()
        addView(context.secondary(context.getString(R.string.look_alike_about), 15), lp(MATCH, WRAP, start = 20, end = 20, bottom = 8))
        val go = context.button("") {
            shell.close(sheet)
            if (chosen.isNotEmpty()) { Indexer.people.move(from, chosen.toList(), target); reload(); shell.toast(R.string.moved) }
        }
        fun label() { go.text = resources.getQuantityString(R.plurals.move_these, chosen.size, chosen.size) }
        alike.chunked(4).forEach { some ->
            addView(context.row {
                some.forEach { s ->
                    addView(object : ImageView(context) {
                        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
                    }.apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(context.getColor(R.color.surface))
                        clipRound(12)
                        isSelected = true
                        contentDescription = context.getString(R.string.face_to_compare)
                        FaceCrops.into(this, s.face)
                        setOnClickListener {
                            if (!chosen.remove(s)) chosen += s
                            isSelected = s in chosen
                            alpha = if (isSelected) 1f else 0.3f
                            label()
                        }
                    }, lp(0, WRAP, 1f, start = 4, end = 4))
                }
                repeat(4 - some.size) { addView(View(context), lp(0, 1, 1f, start = 4, end = 4)) }
            }, lp(MATCH, WRAP, start = 16, end = 16, bottom = 8))
        }
        label()
        addView(go, lp(MATCH, WRAP, start = 20, end = 20, top = 12))
    })

    private fun edit() = shell.push(Sheet(shell, context.getString(R.string.name_and_relation)) { _ ->
        val field = EditText(context).apply {
            setText(person.name)
            setSelectAllOnFocus(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            background = context.rounded(context.getColor(R.color.surface), 12, context.getColor(R.color.dock_outline))
            setPadding(dp(16), dp(12), dp(16), dp(12))
            hint = context.getString(R.string.name)
            minHeight = dp(48)
        }
        addView(field, lp(MATCH, WRAP, start = 20, end = 20))
        addView(context.secondary(context.getString(R.string.several_names)), lp(MATCH, WRAP, start = 20, end = 20, top = 6))
        // The same name twice is allowed: two people can both be Sam.
        val taken = Indexer.people.people().filter { it.id != person.id }.flatMap { it.names }.associateBy { it.lowercase() }
        val same = context.label("", 14).apply { visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        addView(same, lp(MATCH, WRAP, start = 20, end = 20, top = 6))
        fun check() {
            val name = Person.namesIn(field.text.toString()).firstNotNullOfOrNull { taken[it.lowercase()] }
            same.visibility = if (name == null) View.GONE else View.VISIBLE
            if (name != null) same.text = context.getString(R.string.same_name, name)
        }
        check()
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = check()
        })
        addView(context.sectionTitle(context.getString(R.string.relation_to_you)), lp(MATCH, WRAP, start = 20, end = 20, top = 20, bottom = 4))
        var relation = person.relation
        val chips = ArrayList<TextView>()
        resources.getStringArray(R.array.relations).toList().chunked(4).forEach { names ->
            addView(context.chipRow(names.map { r ->
                context.chip(r, r == relation) {
                    relation = if (relation == r) null else r
                    chips.forEach { it.setChipSelected(it.text == relation) }
                }.also { chips += it }
            }, sideDp = 20), lp(MATCH, WRAP))
        }
        addView(context.button(context.getString(R.string.save)) {
            person.name = field.text.toString().trim()
            person.relation = relation
            Indexer.people.name(person.id, person.name, relation)
            marks(); onChanged()
            shell.pop()
        }, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
    })
}

/** Face, name and a few words about them, to tap. */
fun Context.personLine(face: FaceRef?, name: String, about: String, onClick: () -> Unit) = row {
    minimumHeight = dp(64)
    setPadding(dp(20), dp(8), dp(20), dp(8))
    background = ripple(null, 0)
    addView(ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setBackgroundColor(context.getColor(R.color.surface))
        clipCircle()
        if (face != null) FaceCrops.into(this, face) else { setImageResource(R.drawable.ic_people); scaleType = ImageView.ScaleType.CENTER }
    }, lp(48, 48, end = 16))
    addView(context.column { addView(context.label(name, 16)); addView(context.secondary(about)) }, lp(0, WRAP, 1f))
    asButton()
    setOnClickListener { onClick() }
}

/** Whose face is it? Everybody but [except], named people first, or somebody new ([PeopleStore.NEW_PERSON]). */
fun AppShell.pickPerson(except: Int, onPick: (Int) -> Unit) = push(Sheet(this, context.getString(R.string.move_to)) { sheet ->
    fun line(face: FaceRef?, name: String, count: String, run: () -> Unit) = addView(context.personLine(face, name, count) { close(sheet); run() }, lp(MATCH, WRAP))
    line(null, context.getString(R.string.new_person), context.getString(R.string.new_person_about)) { onPick(PeopleStore.NEW_PERSON) }
    Indexer.people.people().filter { it.id != except }.sortedBy { it.name.isEmpty() }.forEach { p ->
        line(p.cover, context.nameOf(p), resources.getQuantityString(R.plurals.photo_count, p.count, p.count)) { onPick(p.id) }
    }
})

/** Yes/no questions for uncertain matches only. An answer is remembered and never asked again. */
class ReviewScreen(private val shell: AppShell, private val onChanged: () -> Unit) : Screen(shell.context) {
    private val header = HeaderOverlay(context, context.getString(R.string.same_person), onPhotos = false, onBack = { shell.pop() })
    private val body = context.column { gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0) }

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        addView(body, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
        ask()
    }

    override fun onRemoved() = onChanged()

    private fun ask() {
        body.removeAllViews()
        val people = Indexer.people.people().associateBy { it.id }
        val left = Indexer.people.questions()
        val question = left.firstOrNull { it.a in people && it.b in people }
        if (question == null) {
            header.setSubtitle("")
            body.addView(context.icon(R.drawable.ic_check), body.lp(48, 48))
            body.addView(context.label(context.getString(R.string.all_done), 20, bold = true), body.lp(WRAP, WRAP, top = 8, bottom = 24))
            body.addView(context.button(context.getString(R.string.back_to_people)) { shell.pop() })
            return
        }
        header.setSubtitle(resources.getQuantityString(R.plurals.questions_left, left.size, left.size))
        fun face(p: Person) = context.column {
            addView(SquareFace(shell, p), lp(MATCH, WRAP))
            addView(context.label(context.nameOf(p), 15, bold = true).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP, top = 8))
            addView(context.secondary(resources.getQuantityString(R.plurals.photo_count, p.count, p.count)).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
            // A face alone can be hard to judge: tap for all their photos.
            asButton()
            setOnClickListener { shell.push(PersonScreen(shell, p) {}) }
        }
        body.addView(context.row {
            addView(face(people.getValue(question.a)), lp(0, WRAP, 1f, end = 6))
            addView(face(people.getValue(question.b)), lp(0, WRAP, 1f, start = 6))
        }, body.lp(MATCH, WRAP))
        fun answer(a: PeopleStore.Answer) { Indexer.people.answer(question, a); ask() }
        body.addView(context.row {
            addView(context.button(context.getString(R.string.no), primary = false) { answer(PeopleStore.Answer.DIFFERENT) }, lp(0, WRAP, 1f, end = 6))
            addView(context.button(context.getString(R.string.yes)) { answer(PeopleStore.Answer.SAME) }, lp(0, WRAP, 1f, start = 6))
        }, body.lp(MATCH, WRAP, top = 32))
        body.addView(context.button(context.getString(R.string.not_sure), primary = false) { answer(PeopleStore.Answer.UNSURE) }.apply { background = context.ripple(null) }, body.lp(WRAP, WRAP, top = 8))
    }

    override fun onInsets(top: Int, bottom: Int) {
        header.setTopInset(top)
        body.setPadding(dp(16), top + dp(64), dp(16), bottom + dp(16))
    }
}

private class SquareFace(shell: AppShell, person: Person) : ImageView(shell.context) {
    init {
        scaleType = ScaleType.CENTER_CROP
        clipRound(16)
        setBackgroundColor(context.getColor(R.color.surface))
        contentDescription = context.getString(R.string.face_to_compare)
        person.cover?.let { FaceCrops.into(this, it) }
    }
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}
