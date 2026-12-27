package dev.sabahat.photos.ui.search

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.FaceCrops
import dev.sabahat.photos.data.FaceRef
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.data.Person
import dev.sabahat.photos.data.Photos
import dev.sabahat.photos.data.Places
import dev.sabahat.photos.data.SearchIndex
import dev.sabahat.photos.domain.Search
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.settings.SettingsScreen
import java.time.LocalDate

/** Search tab: field, filter chips, recent searches and people; while typing, what was understood and the results. */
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
    private val understood = context.column {}
    private val results = photoGrid(shell)
    private val top = context.column {}
    private val page = context.column {}
    private val recent = ArrayList(shell.prefs.getString(PREF_RECENT, "")!!.split('\n').filter { it.isNotEmpty() })

    private var index: SearchIndex? = null
    private var places: Places? = null
    private var people = emptyList<Person>() // named ones, most photographed first
    private var shownIds: LongArray? = null
    private var loads = 0 // only the newest load is used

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
        field.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            remember()
            context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
            true
        }
        fillStart()
        update()
        load()
    }

    private fun load() {
        val app = context.applicationContext
        val load = ++loads
        Thread {
            val next = SearchIndex.load(app.contentResolver) ?: return@Thread
            val named = Indexer.people.people().filter { it.name.isNotEmpty() || it.relation != null }
            val spots = Places.load(app)
            post {
                if (load != loads) return@post
                index = next
                places = spots
                people = named
                fillStart()
                update()
            }
        }.start()
    }

    override fun onShown() = load() // names may have changed
    override fun onPhotos(photos: Photos, visible: Boolean) = load()
    override fun onTrashChanged(restored: Long?) = update()

    private fun search(q: String) {
        field.setText(q)
        field.setSelection(field.text.length)
        remember()
    }

    private fun add(term: String) = search(listOf(field.text.toString().trim(), term).filter { it.isNotEmpty() }.joinToString(" and "))

    private fun remember() {
        val q = field.text.toString().trim()
        if (q.isEmpty() || recent.firstOrNull() == q) return
        recent.removeAll { it.equals(q, true) }
        recent.add(0, q)
        while (recent.size > RECENT) recent.removeAt(recent.lastIndex)
        saveRecent()
    }

    private fun saveRecent() {
        shell.prefs.edit().putString(PREF_RECENT, recent.joinToString("\n")).apply()
        fillStart()
    }

    private fun names(p: Person) = p.name.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun fillStart() {
        start.removeAllViews()
        start.addView(context.chipRow(Filter.entries.filter { it != Filter.PLACES || (places?.located ?: 0) > 0 }.map { f ->
            context.chip(context.getString(f.title), iconRes = f.icon) { pick(f) }
        }), start.lp(MATCH, WRAP, top = 8))

        if (recent.isNotEmpty()) {
            start.addView(context.row {
                addView(context.sectionTitle(context.getString(R.string.recent_searches)), lp(0, WRAP, 1f))
                addView(context.button(context.getString(R.string.clear_all), primary = false) { recent.clear(); saveRecent() }.apply { background = context.ripple(null) })
            }, start.lp(MATCH, WRAP, start = 16, top = 12))
            start.addView(context.chipRow(recent.toList().map { r ->
                // Two targets in one pill: the text searches, the cross removes.
                context.row {
                    background = android.graphics.drawable.InsetDrawable(context.rounded(context.getColor(R.color.surface), 18), 0, dp(6), 0, dp(6))
                    setPadding(0, 0, 0, 0) // the inset is only for the look, not for the size
                    addView(context.label(r, 14).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(14), 0, dp(4), 0)
                        asButton(); setOnClickListener { search(r) }
                    }, lp(WRAP, 48))
                    addView(context.iconButton(R.drawable.ic_close, context.getString(R.string.remove_item, r)) { recent.remove(r); saveRecent() }.apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(14), dp(16), dp(14), dp(16)); background = null
                    }, lp(44, 48))
                }
            }), start.lp(MATCH, WRAP))
        }

        val suggested = people.filter { it.name.isNotEmpty() }.take(8)
        if (suggested.isEmpty()) return
        start.addView(context.sectionTitle(context.getString(R.string.people)), start.lp(MATCH, WRAP, start = 16, end = 16, top = 16, bottom = 8))
        suggested.chunked(4).forEach { four ->
            start.addView(LinearLayout(context).apply {
                four.forEach { p ->
                    val name = names(p).firstOrNull() ?: p.name
                    addView(context.column {
                        addView(face(p.cover), lp(MATCH, 88))
                        addView(context.label(name, 13).singleLine(), lp(WRAP, WRAP, top = 6))
                        contentDescription = name
                        asButton()
                        setOnClickListener { add(name) }
                    }, lp(0, WRAP, 1f, start = 4, end = 4))
                }
                repeat(4 - four.size) { addView(View(context), lp(0, 1, 1f, start = 4, end = 4)) }
            }, start.lp(MATCH, WRAP, start = 12, end = 12, bottom = 14))
        }
    }

    private fun face(ref: FaceRef?) = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipRound(12)
        setBackgroundColor(context.getColor(R.color.surface))
        if (ref != null) FaceCrops.into(this, ref)
    }

    /** A filter chip opens the list of things to pick from. */
    private fun pick(filter: Filter) = shell.push(Sheet(shell, context.getString(filter.title)) { sheet ->
        fun option(text: String, face: FaceRef? = null, note: String? = null) = addView(context.row {
            minimumHeight = dp(if (face == null) 52 else 64)
            setPadding(dp(20), dp(4), dp(20), dp(4))
            background = context.ripple(null, 0)
            if (face != null) addView(face(face), lp(48, 48, end = 16))
            addView(context.label(text, 16), lp(0, WRAP, 1f))
            note?.let { addView(context.secondary(it), lp(WRAP, WRAP, start = 12)) }
            asButton()
            setOnClickListener { shell.pop(); add(text) }
            if (face != null) addView(context.button(context.getString(R.string.leave_out), primary = false) { shell.pop(); add("${Search.NOT_LABEL} $text") }
                .apply { contentDescription = context.getString(R.string.leave_out_name, text) }, lp(WRAP, WRAP, start = 8))
        }, lp(MATCH, WRAP))
        when (filter) {
            Filter.PEOPLE -> {
                val named = people.filter { it.name.isNotEmpty() }
                if (named.isEmpty()) addView(context.secondary(context.getString(R.string.nobody_named), 15), lp(MATCH, WRAP, start = 20, end = 20))
                named.forEach { option(names(it).firstOrNull() ?: it.name, it.cover) }
            }
            Filter.DATES -> {
                resources.getStringArray(R.array.date_ranges).forEach { option(it) }
                index?.photos?.map { it.day.year }?.distinct()?.forEach { option(it.toString()) }
            }
            Filter.PLACES -> {
                val list = places?.list
                if (list != null) list.distinctBy { it.name }.forEach { p -> option(p.name, note = p.town.around) }
                else {
                    val n = places?.located ?: 0
                    addView(context.secondary(resources.getQuantityString(R.plurals.places_offer, n, n), 15), lp(MATCH, WRAP, start = 20, end = 20))
                    lateinit var get: TextView
                    get = context.button(context.getString(R.string.download_places)) {
                        get.isEnabled = false
                        get.setText(R.string.downloading)
                        shell.downloadPlaces { shell.close(sheet); load() }
                    }
                    addView(get, lp(MATCH, WRAP, start = 20, end = 20, top = 16))
                }
            }
            Filter.TYPES -> resources.getStringArray(R.array.photo_types).forEach { option(it) }
        }
    })

    private fun update() {
        val text = field.text.toString()
        clear.visibility = if (text.isEmpty()) View.INVISIBLE else View.VISIBLE
        val index = index
        val search = index?.let {
            Search(
                people.map { p -> Search.Someone(names(p), p.relation, p.ids) },
                resources.getStringArray(R.array.relations).toList(),
                it.screenshots, it.videos,
                shell.favourites.newestFirst().toHashSet(),
                LocalDate.now(),
                places?.named.orEmpty(),
            )
        }
        val terms = search?.read(text).orEmpty()
        val searching = terms.isNotEmpty()
        startScroll.visibility = if (searching) View.GONE else View.VISIBLE
        understood.visibility = if (searching) View.VISIBLE else View.GONE
        results.visibility = understood.visibility
        if (search == null || index == null || !searching) { shownIds = null; return }

        val ids = search.find(terms, index.photos).filterNot(shell::isTrashed).toLongArray()
        understood.removeAllViews()
        understood.addView(context.chipRow(terms.map { t ->
            context.chip(t.label, selected = !t.excluded, iconRes = icon(t.kind), trailing = R.drawable.ic_close) {
                search(terms.filter { it !== t }.joinToString(" and ") { it.label })
            }.apply<TextView> { contentDescription = context.getString(R.string.item_remove, t.label) }
        }), understood.lp(MATCH, WRAP, top = 4))
        understood.addView(context.secondary(
            if (ids.isEmpty()) context.getString(R.string.no_matches) else resources.getQuantityString(R.plurals.matches, ids.size, ids.size),
        ), understood.lp(WRAP, WRAP, start = 16, bottom = 8))
        // A photo is left out by the faces found in it, and some faces are not found.
        if (terms.any { it.excluded && it.kind == Search.Kind.PERSON }) understood.addView(context.secondary(context.getString(R.string.missed_faces)), understood.lp(WRAP, WRAP, start = 16, end = 16, bottom = 8))
        if (shownIds?.contentEquals(ids) != true) {
            shownIds = ids
            results.showPhotos(shell, ids, tap = { remember(); false })
        }
    }

    private fun icon(kind: Search.Kind) = when (kind) {
        Search.Kind.PERSON -> R.drawable.ic_people
        Search.Kind.DATE -> R.drawable.ic_calendar
        Search.Kind.TYPE -> R.drawable.ic_type
        Search.Kind.PLACE -> R.drawable.ic_places
        Search.Kind.UNKNOWN -> R.drawable.ic_search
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
        PEOPLE(R.string.people, R.drawable.ic_people), PLACES(R.string.places, R.drawable.ic_places), DATES(R.string.dates, R.drawable.ic_calendar), TYPES(R.string.types, R.drawable.ic_type),
    }

    private companion object {
        const val PREF_RECENT = "recent_searches"
        const val RECENT = 8
    }
}
