package dev.sabahat.photos.ui.people

import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Samples.Person
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.grid.HeaderOverlay

/** One person: all their photos, with chips for how many people are in the picture. */
class PersonScreen(shell: AppShell, private val person: Person, private val onChanged: () -> Unit) :
    PhotoListScreen(shell, person.name, "", person.ids) {

    init {
        header.addAction(R.drawable.ic_edit, context.getString(R.string.name_and_relation)) { edit() }
        // Made-up split of the sample photos. A chip without photos is left out.
        val groups = resources.getStringArray(R.array.person_filters).mapIndexed { i, name ->
            name to if (i == 0) person.ids else person.ids.filterIndexed { n, _ -> n % 7 % 4 == i - 1 }.toLongArray()
        }.filter { it.second.isNotEmpty() }
        val views = ArrayList<TextView>()
        groups.forEach { (name, ids) ->
            views += context.chip(context.getString(R.string.filter_chip, name, if (ids === person.ids) person.count else ids.size), ids === person.ids) {
                views.forEachIndexed { i, v -> v.setChipSelected(groups[i].first == name) }
                show(ids)
            }
        }
        chips = context.chipRow(views)
        refresh()
    }

    private fun refresh() {
        header.setTitle(person.name)
        header.setSubtitle(context.getString(R.string.sample_data_after, listOfNotNull(person.relation, resources.getQuantityString(R.plurals.photo_count, person.count, person.count)).joinToString(" · ")))
    }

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
            person.name = field.text.toString().ifBlank { person.name }
            person.relation = relation
            refresh(); onChanged()
            shell.pop()
        }, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
    })
}

/** Yes/no questions for uncertain matches only. An answer is remembered and never asked again. */
class ReviewScreen(private val shell: AppShell) : Screen(shell.context) {
    private val header = HeaderOverlay(context, context.getString(R.string.same_person), onPhotos = false, onBack = { shell.pop() })
    private val body = context.column { gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0) }
    private var question = 0

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        addView(body, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
        ask()
    }

    private fun ask() {
        body.removeAllViews()
        if (question >= TOTAL) {
            header.setSubtitle("")
            body.addView(context.icon(R.drawable.ic_check), body.lp(48, 48))
            body.addView(context.label(context.getString(R.string.all_done), 20, bold = true), body.lp(WRAP, WRAP, top = 8, bottom = 24))
            body.addView(context.button(context.getString(R.string.back_to_people)) { shell.pop() })
            return
        }
        header.setSubtitle(context.getString(R.string.question_progress, question + 1, TOTAL))
        val people = shell.samples.people
        fun face(p: Person, n: Int) = context.column {
            addView(SquareFace(shell, p.ids[(p.ids.size - 1 - n).coerceAtLeast(0)]), lp(MATCH, WRAP))
            addView(context.label(p.name, 15, bold = true).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP, top = 8))
            addView(context.secondary(resources.getQuantityString(R.plurals.photo_count, p.count, p.count)).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        }
        body.addView(context.row {
            addView(face(people[question], 1), lp(0, WRAP, 1f, end = 6))
            addView(face(people[question + 5], 0), lp(0, WRAP, 1f, start = 6))
        }, body.lp(MATCH, WRAP))
        fun next() { question++; ask() }
        body.addView(context.row {
            addView(context.button(context.getString(R.string.no), primary = false) { next() }, lp(0, WRAP, 1f, end = 6))
            addView(context.button(context.getString(R.string.yes)) { next() }, lp(0, WRAP, 1f, start = 6))
        }, body.lp(MATCH, WRAP, top = 32))
        body.addView(context.button(context.getString(R.string.not_sure), primary = false) { next() }.apply { background = context.ripple(null) }, body.lp(WRAP, WRAP, top = 8))
    }

    override fun onInsets(top: Int, bottom: Int) {
        header.setTopInset(top)
        body.setPadding(dp(16), top + dp(64), dp(16), bottom + dp(16))
    }

    private companion object { const val TOTAL = 4 }
}

private class SquareFace(shell: AppShell, id: Long) : ImageView(shell.context) {
    init {
        scaleType = ScaleType.CENTER_CROP
        clipRound(16)
        setBackgroundColor(context.getColor(R.color.surface))
        contentDescription = context.getString(R.string.face_to_compare)
        shell.loader.into(this, id, dp(180))
    }
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}
