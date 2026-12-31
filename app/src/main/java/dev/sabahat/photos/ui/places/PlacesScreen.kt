package dev.sabahat.photos.ui.places

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Place
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.collections.MixedListScreen
import dev.sabahat.photos.ui.collections.countOf
import dev.sabahat.photos.ui.grid.HeaderOverlay
import dev.sabahat.photos.ui.settings.SettingsScreen
import kotlin.math.hypot

/** Places, opened from Collections: map on the top third, a floating card for the selected place, all place groups below. */
class PlacesScreen(private val shell: AppShell, private val places: List<Place>) : Screen(shell.context) {
    private val header = HeaderOverlay(context, context.getString(R.string.places), onPhotos = false, onBack = { shell.pop() }).apply { setSubtitle(resources.getQuantityString(R.plurals.place_count, places.size, places.size)) }
    private val map = MapView(context, places) { select(it) }
    private val cardPhoto = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipRound(10) }
    private val cardName = context.label("", 15, bold = true).singleLine()
    private val cardCount = context.secondary("").singleLine()
    private var selected = places[0]
    private val card: View
    private val list = RecyclerView(context)

    init {
        setBackgroundColor(context.getColor(R.color.background))
        isClickable = true
        card = context.row {
            background = context.ripple(context.rounded(context.getColor(R.color.dock), 16, context.getColor(R.color.dock_outline)), 16)
            elevation = dp(4).toFloat()
            setPadding(dp(8), dp(8), dp(8), dp(8))
            addView(cardPhoto, lp(48, 48))
            addView(context.column { addView(cardName); addView(cardCount) }, lp(0, WRAP, 1f, start = 12))
            addView(context.icon(R.drawable.ic_chevron), lp(24, 24))
            asButton()
            setOnClickListener { open(selected) }
        }
        list.apply {
            layoutManager = GridLayoutManager(context, (resources.configuration.screenWidthDp / 140).coerceIn(3, 8)).apply {
                val span = spanCount
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(p: Int) = if (p == 0) span else 1 }
            }
            clipToPadding = false
            adapter = Groups()
        }
        addView(list, LayoutParams(MATCH, MATCH))
        addView(map, LayoutParams(MATCH, 0))
        addView(header, LayoutParams(MATCH, WRAP))
        addView(card, LayoutParams(minOf(dp(280), resources.displayMetrics.widthPixels - dp(32)), WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        select(selected)
    }

    private fun select(p: Place) {
        selected = p
        map.selected = p
        shell.loader.into(cardPhoto, p.ids.first(), dp(48))
        cardName.text = p.name
        cardCount.text = listOf(p.town.around, context.countOf(p.ids.asList())).filter { it.isNotEmpty() }.joinToString(" · ")
        card.contentDescription = context.getString(R.string.name_and_count, p.name, context.countOf(p.ids.asList()))
    }

    private fun open(p: Place) = shell.push(MixedListScreen(shell, p.name, context.countOf(p.ids.asList()), p.ids))

    override fun onInsets(top: Int, bottom: Int) {
        header.setTopInset(top)
        val mapH = maxOf(resources.displayMetrics.heightPixels * 36 / 100, top + dp(230))
        map.topInset = top + dp(56)
        map.bottomInset = dp(84)
        map.layoutParams = map.layoutParams.apply { height = mapH }
        (card.layoutParams as LayoutParams).topMargin = mapH - dp(76)
        (list.layoutParams as LayoutParams).topMargin = mapH
        list.setPadding(dp(12), 0, dp(12), bottom)
        requestLayout()
    }

    private inner class Groups : RecyclerView.Adapter<Groups.Holder>() {
        inner class Holder(v: View, val photo: ImageView?, val name: TextView?, val count: TextView?) : RecyclerView.ViewHolder(v)

        override fun getItemCount() = places.size + 1
        override fun getItemViewType(p: Int) = if (p == 0) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            if (type == 0) return Holder(context.sectionTitle(context.getString(R.string.place_groups)).apply { setPadding(dp(4), dp(16), dp(4), dp(10)) }, null, null, null)
            val photo = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(context.getColor(R.color.surface)) }
            val name = context.label("", 13, -1, bold = true).singleLine()
            val count = context.label("", 11, 0xE6FFFFFF.toInt()).singleLine()
            val cell = object : FrameLayout(context) {
                override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w), MeasureSpec.EXACTLY))
            }
            cell.apply {
                clipRound(12)
                foreground = context.ripple(null, 12)
                addView(photo, FrameLayout.LayoutParams(MATCH, MATCH))
                addView(context.column {
                    setBackgroundColor(0x99000000.toInt())
                    setPadding(dp(8), dp(5), dp(8), dp(6))
                    addView(name); addView(count)
                }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                asButton()
            }
            return Holder(cell, photo, name, count)
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            if (position == 0) return
            val p = places[position - 1]
            shell.loader.into(h.photo!!, p.ids.first(), dp(120))
            h.name!!.text = p.name
            h.count!!.text = context.countOf(p.ids.asList())
            h.itemView.contentDescription = context.getString(R.string.name_and_count, p.name, context.countOf(p.ids.asList()))
            h.itemView.setOnClickListener { select(p); open(p) }
        }
    }
}

/**
 * A pin per place over a [StreetPattern]: it only looks like a map, the streets are not real ones. The pins sit where
 * they are relative to each other. A real offline outline is deferred.
 */
class MapView(context: Context, private val places: List<Place>, private val onPick: (Place) -> Unit) : View(context) {
    var selected: Place? = null
        set(value) { field = value; invalidate() }
    var topInset = 0
    var bottomInset = 0

    private val streets = StreetPattern(context)
    private val pin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text_secondary) }
    private val pinOn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.surface); style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat() }

    init {
        setBackgroundColor(context.getColor(R.color.surface))
        contentDescription = context.getString(R.string.map_description, places.size)
    }

    // Fit all places in the area between header and card, with the same scale both ways.
    private val midLat = (places.minOf { it.town.lat } + places.maxOf { it.town.lat }) / 2
    private val midLon = (places.minOf { it.town.lon } + places.maxOf { it.town.lon }) / 2
    private fun scale() = minOf(
        (height - topInset - bottomInset - dp(24)) / (places.maxOf { it.town.lat } - places.minOf { it.town.lat }).coerceAtLeast(1.0),
        (width - dp(48)) / (places.maxOf { it.town.lon } - places.minOf { it.town.lon }).coerceAtLeast(1.0),
    )
    private fun x(lon: Double) = (width / 2 + (lon - midLon) * scale()).toFloat()
    private fun y(lat: Double) = (topInset + (height - topInset - bottomInset) / 2 - (lat - midLat) * scale()).toFloat()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = streets.layOut(w, h)

    override fun onDraw(c: Canvas) {
        streets.draw(c)
        for (p in places) if (p !== selected) dot(c, p, 5, pin)
        selected?.let { dot(c, it, 9, pinOn) }
    }

    private fun dot(c: Canvas, p: Place, r: Int, paint: Paint) {
        c.drawCircle(x(p.town.lon), y(p.town.lat), dp(r).toFloat(), paint)
        c.drawCircle(x(p.town.lon), y(p.town.lat), dp(r + 1).toFloat(), ring)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val near = places.minByOrNull { hypot(x(it.town.lon) - e.x, y(it.town.lat) - e.y) }
            if (near != null && hypot(x(near.town.lon) - e.x, y(near.town.lat) - e.y) < dp(32)) onPick(near)
        }
        return true
    }
}
