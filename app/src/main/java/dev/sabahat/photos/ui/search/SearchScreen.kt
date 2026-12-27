package dev.sabahat.photos.ui.search

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.settings.SettingsScreen

/** Search tab: field, filter chips, recent searches and suggestions; while typing, what was understood and the results. */
class SearchScreen(private val shell: AppShell) : Screen(shell.context) {
    private val field = EditText(context).apply {
        hint = context.getString(R.string.search_hint)
        setHintTextColor(context.getColor(R.color.text_secondary))
        background = null
        textSize = 16f
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        maxLines = 1
        setPadding(dp(12), 0, dp(4), 0)
    }
    private val clear = context.iconButton(R.drawable.ic_close, context.getString(R.string.clear)) { field.setText("") }
    private val start = context.column {}
    private val startScroll = ScrollView(context).apply { clipToPadding = false; addView(start, LayoutParams(MATCH, WRAP)) }
    private val understood = LinearLayout(context)
    private val results = photoGrid(shell)
    private val top = context.column {}
    private val page = context.column {}
    private val recent = arrayListOf("goa", "person 3", "march 2024", "screenshots")

    private val types = resources.getStringArray(R.array.photo_types).toList()

    private class Term(val text: String, val icon: Int)

    init {
        setBackgroundColor(context.getColor(R.color.background))
        val box = context.row {
            background = context.rounded(context.getColor(R.color.surface), 28)
            addView(context.icon(R.drawable.ic_search), lp(24, 24, start = 16))
            addView(field, lp(0, 56, 1f))
            addView(clear, lp(48, 48, end = 4))
        }
        top.addView(context.row {
            addView(box, lp(0, 56, 1f))
            addView(context.iconButton(R.drawable.ic_settings, context.getString(R.string.settings)) { shell.push(SettingsScreen(shell)) }, lp(48, 48, start = 4))
        }, top.lp(MATCH, 56, start = 16, end = 8, top = 8))
        page.addView(top, page.lp(MATCH, WRAP))
        page.addView(understood, page.lp(MATCH, WRAP))
        page.addView(startScroll, page.lp(MATCH, 0, 1f))
        page.addView(results, page.lp(MATCH, 0, 1f))
        addView(page, LayoutParams(MATCH, MATCH))
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable) = update()
        })
        fillStart()
        update()
    }

    private fun search(q: String) { field.setText(q); field.setSelection(field.text.length) }

    private fun fillStart() {
        start.removeAllViews()
        start.addView(context.chipRow(Filter.entries.map { f ->
            context.chip(context.getString(f.title), iconRes = f.icon) { pick(f) }
        }), start.lp(MATCH, WRAP, top = 8))

        if (recent.isNotEmpty()) {
            start.addView(context.row {
                addView(context.sectionTitle(context.getString(R.string.recent_searches)), lp(0, WRAP, 1f))
                addView(context.button(context.getString(R.string.clear_all), primary = false) { recent.clear(); fillStart() }.apply { background = context.ripple(null) })
            }, start.lp(MATCH, WRAP, start = 16, top = 12))
            start.addView(context.chipRow(recent.toList().map { r ->
                // Two targets in one pill: the text searches, the cross removes.
                context.row {
                    background = android.graphics.drawable.InsetDrawable(context.rounded(context.getColor(R.color.surface), 18), 0, dp(6), 0, dp(6))
                    setPadding(0, 0, 0, 0) // the inset is only for the look, not for the size
                    addView(context.label(r, 14).apply {
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(dp(14), 0, dp(4), 0)
                        asButton(); setOnClickListener { search(r) }
                    }, lp(WRAP, 48))
                    addView(context.iconButton(R.drawable.ic_close, context.getString(R.string.remove_item, r)) { recent.remove(r); fillStart() }.apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(14), dp(16), dp(14), dp(16)); background = null
                    }, lp(44, 48))
                }
            }), start.lp(MATCH, WRAP))
        }

        start.addView(context.sectionTitle(context.getString(R.string.suggestions)), start.lp(MATCH, WRAP, start = 16, end = 16, top = 16, bottom = 8))
        val s = shell.samples
        val items = s.places.take(2).map { it.name to it.ids.last() } + s.people.take(4).map { it.name to it.ids.last() } + s.places.drop(2).take(2).map { it.name to it.ids.last() }
        items.chunked(4).forEach { four ->
            start.addView(LinearLayout(context).apply {
                four.forEach { (name, id) ->
                    addView(context.column {
                        addView(ImageView(context).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            clipRound(12)
                            setBackgroundColor(context.getColor(R.color.surface))
                            shell.loader.into(this, id, dp(96))
                        }, lp(MATCH, 88))
                        addView(context.label(name, 13).singleLine(), lp(WRAP, WRAP, top = 6))
                        contentDescription = name
                        asButton()
                        setOnClickListener { search(name) }
                    }, lp(0, WRAP, 1f, start = 4, end = 4))
                }
            }, start.lp(MATCH, WRAP, start = 12, end = 12, bottom = 14))
        }
        start.addView(context.secondary(context.getString(R.string.sample_data)), start.lp(WRAP, WRAP, start = 16))
    }

    /** A filter chip opens the list of things to pick from. */
    private fun pick(filter: Filter) = shell.push(Sheet(shell, context.getString(filter.title)) { _ ->
        val options = when (filter) {
            Filter.PEOPLE -> shell.samples.people.map { it.name }
            Filter.PLACES -> shell.samples.places.map { it.name }
            Filter.DATES -> resources.getStringArray(R.array.date_ranges).toList()
            Filter.TYPES -> types
        }
        options.forEach { o ->
            addView(context.label(o, 16).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                minHeight = dp(52)
                setPadding(dp(20), 0, dp(20), 0)
                background = context.ripple(null, 0)
                asButton()
                setOnClickListener {
                    shell.pop()
                    search(listOf(field.text.toString().trim(), o).filter { it.isNotEmpty() }.joinToString(" and "))
                }
            }, lp(MATCH, WRAP))
        }
    })

    private fun terms(): List<Term> = field.text.split(Regex("\\s+and\\s+|,", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.isNotEmpty() }.map { t ->
        Term(t, when {
            shell.samples.people.any { it.name.equals(t, true) || it.relation.equals(t, true) } -> R.drawable.ic_people
            shell.samples.places.any { it.name.equals(t, true) } -> R.drawable.ic_places
            types.any { it.equals(t, true) } -> R.drawable.ic_type
            t.any { it.isDigit() } || t.startsWith("this ", true) || t.startsWith("last ", true) || t.equals("today", true) -> R.drawable.ic_calendar
            else -> R.drawable.ic_search
        })
    }

    private fun update() {
        val terms = terms()
        val searching = terms.isNotEmpty()
        clear.visibility = if (field.text.isEmpty()) View.INVISIBLE else View.VISIBLE
        startScroll.visibility = if (searching) View.GONE else View.VISIBLE
        understood.visibility = if (searching) View.VISIBLE else View.GONE
        results.visibility = understood.visibility
        if (!searching) return
        understood.removeAllViews()
        understood.orientation = LinearLayout.VERTICAL
        understood.addView(context.chipRow(terms.map { t ->
            context.chip(t.text, selected = true, iconRes = t.icon, trailing = R.drawable.ic_close) {
                search(terms.filter { it !== t }.joinToString(" and ") { it.text })
            }.apply<TextView> { contentDescription = context.getString(R.string.item_remove, t.text) }
        }), understood.lp(MATCH, WRAP, top = 4))
        val ids = shell.samples.people[terms.size % 5 + 1].ids // the search itself comes with M5.1
        understood.addView(context.secondary(resources.getQuantityString(R.plurals.matches, ids.size, ids.size)), understood.lp(WRAP, WRAP, start = 16, bottom = 8))
        results.showPhotos(shell, ids)
    }

    override fun onBack(): Boolean {
        if (field.text.isEmpty()) return false
        field.setText("")
        return true
    }

    override fun contentBottom() =
        if (results.visibility == View.VISIBLE) page.top + results.top + results.contentBottom() else page.top + startScroll.top + startScroll.contentBottom()

    override fun onInsets(top: Int, bottom: Int) {
        page.setPadding(0, top, 0, 0)
        startScroll.setPadding(0, 0, 0, bottom)
        results.setPadding(0, 0, 0, bottom)
    }

    private enum class Filter(val title: Int, val icon: Int) {
        PEOPLE(R.string.people, R.drawable.ic_people), PLACES(R.string.places, R.drawable.ic_places),
        DATES(R.string.dates, R.drawable.ic_calendar), TYPES(R.string.types, R.drawable.ic_type),
    }
}
