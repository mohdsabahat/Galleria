package dev.sabahat.photos.ui.collections

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Videos
import dev.sabahat.photos.data.Collections
import dev.sabahat.photos.data.Places
import dev.sabahat.photos.data.Photos
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.grid.HeaderOverlay
import dev.sabahat.photos.ui.places.PlacesScreen
import dev.sabahat.photos.ui.settings.SettingsScreen
import java.time.format.DateTimeFormatter

/**
 * Collections tab: this day in earlier years as a slideshow behind the heading, then memories, places, kinds of photos, albums and what helps to free space. A section without photos is
 * left out. Everything but the places (sample data until M3.2) is real.
 */
class CollectionsScreen(private val shell: AppShell) : Screen(shell.context) {
    private val header = HeaderOverlay(context, context.getString(R.string.collections), onPhotos = false)
    private val body = context.column {}
    private val scroll = ScrollView(context).apply { clipToPadding = false; addView(body, LayoutParams(MATCH, WRAP)) }
    private var data: Collections? = null
    private var places: Places? = null
    private var top = 0
    private var bottom = 0
    private val hero = OnThisDay(context, shell.loader, { shell.onTop(this) && hasWindowFocus() && overHero() }, ::openDay)
    private var heroShown = false
    override val darkTop get() = header.onPhotos
    private var shownFavourites = -1

    init {
        setBackgroundColor(context.getColor(R.color.background))
        addView(scroll, LayoutParams(MATCH, MATCH))
        addView(header, LayoutParams(MATCH, WRAP))
        header.addAction(R.drawable.ic_settings, context.getString(R.string.settings)) { shell.push(SettingsScreen(shell)) }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> colourHeader() }
        load()
    }

    /** Is the slideshow still behind the heading? */
    private fun overHero() = heroShown && scroll.scrollY < heroHeight() - top - dp(HeaderOverlay.CONTENT_DP)

    private fun heroHeight() = minOf(resources.displayMetrics.widthPixels * 9 / 10, resources.displayMetrics.heightPixels / 2) + top

    /** White over the photo, the page's own colours once it has scrolled away. */
    private fun colourHeader() {
        if (header.onPhotos == overHero()) return
        header.onPhotos = overHero()
        shell.updateStatusBar()
    }

    private fun openDay(s: OnThisDay.Slide) {
        val m = data?.today?.getOrNull(s.set) ?: return
        shell.push(MixedListScreen(shell, s.title, s.sub, m.ids))
    }

    /** Up to [SLIDES] photos, spread evenly over each year. */
    private fun slides(d: Collections): List<OnThisDay.Slide> {
        val each = (SLIDES / d.today.size.coerceAtLeast(1)).coerceAtLeast(2)
        return d.today.flatMapIndexed { i, m ->
            val ids = m.ids.filterNot(shell::isTrashed)
            val some = if (ids.size <= each) ids else List(each) { ids[it * ids.size / each] }
            val ago = resources.getQuantityString(R.plurals.years_ago, m.yearsAgo, m.yearsAgo)
            val over = if (m.exact) context.getString(R.string.on_this_day) else context.getString(R.string.this_week_in, m.day.year)
            val sub = (if (m.exact) m.day.format(DateTimeFormatter.ofPattern("d MMMM yyyy")) + " · " else "") + context.countOf(ids)
            some.map { OnThisDay.Slide(it, i, over, ago, sub) }
        }.take(SLIDES)
    }

    private fun load() {
        val app = context.applicationContext
        Thread {
            val next = Collections.load(app.contentResolver) ?: return@Thread
            val spots = Places.load(app)
            post { data = next; places = spots; fill() }
        }.start()
    }

    override fun onPhotos(photos: Photos, visible: Boolean) = load()
    override fun onShown() { if (data != null && favourites().size != shownFavourites) fill() }

    private fun favourites() = data?.let { d -> shell.favourites.newestFirst().filter { it in d.all }.toLongArray() } ?: LongArray(0)

    private fun fill() {
        val d = data ?: return
        body.removeAllViews()
        val slides = slides(d)
        heroShown = slides.isNotEmpty()
        if (heroShown) { hero.show(slides); body.addView(hero, LinearLayout.LayoutParams(MATCH, heroHeight())) }
        placeBody()
        if (d.memories.isNotEmpty()) {
            section(R.string.memories)
            body.addView(strip(d.memories.map(::memoryCard)), body.lp(MATCH, WRAP))
        }
        places?.let(::fillPlaces)

        section(R.string.types)
        val favourites = favourites().also { shownFavourites = it.size }
        kind(R.drawable.ic_heart, R.string.favourites, favourites)
        kind(R.drawable.ic_library, R.string.all_photos, d.photos)
        kind(R.drawable.ic_video, R.string.videos, d.videos)
        kind(R.drawable.ic_device, R.string.screenshots, d.screenshots)

        section(R.string.albums, action = if (d.albums.size > FEW_ALBUMS) ({ shell.push(AlbumsScreen(shell, d.albums)) }) else null)
        body.addView(albumRows(shell, d.albums.take(FEW_ALBUMS)))

        section(R.string.clean_up)
        if (d.videos.isNotEmpty()) row(R.drawable.ic_video, context.getString(R.string.large_videos), Formatter.formatShortFileSize(context, d.videoBytes.filter { it >= LargeVideosScreen.LARGE }.sum())) { shell.push(LargeVideosScreen(shell, d.videos, d.videoBytes)) }
        row(R.drawable.ic_copies, context.getString(R.string.exact_copies), null) { shell.push(AllCopiesScreen(shell)) }
        if (Build.VERSION.SDK_INT >= 30) row(R.drawable.ic_delete, context.getString(R.string.trash), null) { shell.push(TrashScreen(shell)) }
    }

    /** Nothing at all when no photo has a position; an offer while the names are not there. */
    private fun fillPlaces(p: Places) {
        if (p.located == 0) return
        val list = p.list
        if (list == null) {
            section(R.string.places)
            lateinit var get: TextView
            get = context.button(context.getString(R.string.download_places), primary = false) {
                get.isEnabled = false
                get.setText(R.string.downloading)
                shell.downloadPlaces { load() }
            }
            body.addView(context.secondary(resources.getQuantityString(R.plurals.places_offer, p.located, p.located), 15), body.lp(MATCH, WRAP, start = 16, end = 16))
            body.addView(get, body.lp(WRAP, WRAP, start = 16, top = 8))
            return
        }
        if (list.isEmpty()) return
        section(R.string.places) { shell.push(PlacesScreen(shell, list)) }
        body.addView(strip(list.take(FEW_PLACES).map { one ->
            val sub = context.countOf(one.ids.asList())
            tile(one.name, sub, one.ids.first(), PLACE_DP, PLACE_DP) { shell.push(MixedListScreen(shell, one.name, sub, one.ids)) }
        }), body.lp(MATCH, WRAP))
    }

    private fun count(n: Int) = resources.getQuantityString(R.plurals.photo_count, n, n)

    private fun section(title: Int, note: Int = 0, action: (() -> Unit)? = null) = body.addView(context.row {
        minimumHeight = dp(48)
        addView(context.sectionTitle(context.getString(title)))
        addView(if (note != 0) context.secondary(context.getString(note)) else View(context), lp(0, WRAP, 1f, start = 8))
        action?.let { a ->
            addView(context.label(context.getString(R.string.see_all), 14, bold = true).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                background = context.ripple(null)
                contentDescription = context.getString(R.string.see_all_of, context.getString(title))
                asButton(); setOnClickListener { a() }
            }, lp(WRAP, 48))
        }
    }, body.lp(MATCH, WRAP, start = 16, end = 4, top = 12))

    private fun kind(icon: Int, name: Int, ids: LongArray) {
        if (ids.isNotEmpty()) row(icon, context.getString(name), "%,d".format(ids.size)) { shell.push(MixedListScreen(shell, context.getString(name), context.countOf(ids.asList()), ids)) }
    }

    private fun row(icon: Int, name: String, value: String?, onClick: () -> Unit) = body.addView(context.row {
        minimumHeight = dp(56)
        setPadding(dp(16), 0, dp(16), 0)
        background = context.ripple(null, 0)
        addView(context.icon(icon), lp(24, 24, end = 16))
        addView(context.label(name, 16), lp(0, WRAP, 1f))
        value?.let { addView(context.secondary(it, 15), lp(WRAP, WRAP, end = 8)) }
        addView(context.icon(R.drawable.ic_chevron, context.getColor(R.color.text_secondary)), lp(24, 24))
        asButton(); setOnClickListener { onClick() }
    }, body.lp(MATCH, WRAP))

    private fun strip(cards: List<View>) = context.chipRow(cards)

    private fun memoryCard(m: Collections.Memory): View {
        val title = m.day.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
        val sub = context.countOf(m.ids.asList())
        return tile(title, sub, m.cover, 200, 260, large = true) { shell.push(MixedListScreen(shell, title, sub, m.ids)) }
    }

    private fun tile(title: String, sub: String, id: Long, w: Int, h: Int, large: Boolean = false, onClick: () -> Unit) = FrameLayout(context).apply {
        val radius = if (large) 20 else 12
        layoutParams = ViewGroup.LayoutParams(dp(w), dp(h))
        clipRound(radius)
        foreground = context.ripple(null, radius)
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(context.getColor(R.color.surface))
            shell.loader.into(this, id, dp(maxOf(w, h)))
        }, FrameLayout.LayoutParams(dp(w), dp(h)))
        addView(context.column {
            // Only as dark as white text needs, and only where the text is.
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0x99000000.toInt(), 0xCC000000.toInt()))
            val side = if (large) 16 else 10
            setPadding(dp(side), dp(if (large) 48 else 24), dp(side), dp(if (large) 14 else 8))
            addView(context.label(title, if (large) 22 else 14, -1, bold = true).singleLine())
            addView(context.label(sub, if (large) 14 else 12, 0xE6FFFFFF.toInt()).singleLine())
        }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        contentDescription = context.getString(R.string.name_and_count, title, sub)
        asButton(); setOnClickListener { onClick() }
    }.let { t -> FrameLayout(context).apply { addView(t, FrameLayout.LayoutParams(dp(w), dp(h))) } }

    override fun contentBottom() = scroll.contentBottom()

    override fun onInsets(top: Int, bottom: Int) {
        this.top = top
        this.bottom = bottom
        header.setTopInset(top)
        if (heroShown) hero.layoutParams = hero.layoutParams.apply { height = heroHeight() }
        placeBody()
    }

    private fun placeBody() {
        scroll.setPadding(0, if (heroShown) 0 else top + dp(HeaderOverlay.CONTENT_DP), 0, bottom + dp(8))
        colourHeader()
    }

    private companion object {
        const val FEW_ALBUMS = 6
        const val SLIDES = 20
        const val PLACE_DP = 128
        const val FEW_PLACES = 10
    }
}

/** "12 photos · 3 videos", without the kind that is not there. */
internal fun Context.countOf(ids: List<Long>): String {
    val videos = ids.count { it in Videos }
    fun some(name: Int, n: Int) = resources.getQuantityString(name, n, n)
    return when (videos) {
        0 -> some(R.plurals.photo_count, ids.size)
        ids.size -> some(R.plurals.video_count, videos)
        else -> some(R.plurals.photo_count, ids.size - videos) + " · " + some(R.plurals.video_count, videos)
    }
}

/** Every album, largest first. */
class AlbumsScreen(shell: AppShell, albums: List<Collections.Album>) : PageScreen(shell, shell.context.getString(R.string.albums)) {
    init { body.addView(albumRows(shell, albums)) }
}

private fun albumRows(shell: AppShell, albums: List<Collections.Album>): View {
    val c = shell.context
    val perRow = (c.resources.configuration.screenWidthDp / 140).coerceIn(3, 8)
    val side = (c.resources.displayMetrics.widthPixels - c.dp(24)) / perRow - c.dp(8)
    return c.column {
        setPadding(dp(12), 0, dp(12), 0)
        albums.chunked(perRow).forEach { some ->
            addView(LinearLayout(c).apply {
                some.forEach { a ->
                    val count = c.countOf(a.ids.asList())
                    addView(c.column {
                        addView(ImageView(c).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            setBackgroundColor(c.getColor(R.color.surface))
                            clipRound(12)
                            foreground = c.ripple(null, 12)
                            shell.loader.into(this, a.ids[0], side)
                        }, LinearLayout.LayoutParams(MATCH, side))
                        addView(c.label(a.name, 14, bold = true).singleLine(), lp(WRAP, WRAP, top = 6))
                        addView(c.secondary("%,d".format(a.ids.size)))
                        contentDescription = c.getString(R.string.name_and_count, a.name, count)
                        asButton()
                        setOnClickListener { shell.push(MixedListScreen(shell, a.name, count, a.ids)) }
                    }, lp(0, WRAP, 1f, start = 4, end = 4))
                }
                repeat(perRow - some.size) { addView(View(c), lp(0, 1, 1f, start = 4, end = 4)) }
            }, lp(MATCH, WRAP, bottom = 16))
        }
    }
}
