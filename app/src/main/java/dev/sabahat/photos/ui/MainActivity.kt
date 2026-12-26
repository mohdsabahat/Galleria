package dev.sabahat.photos.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.PhotoRepository
import dev.sabahat.photos.data.ThumbnailLoader
import kotlin.math.roundToInt

/**
 * M0.1 grid speed spike. Shows [TARGET_COUNT] photos (real ones, cycled if the phone has fewer).
 * Intent extra "span" (default 3) sets the column count. Metrics go to logcat, tag GridSpike.
 */
class MainActivity : Activity() {
    private var loader: ThumbnailLoader? = null
    private var scrollFrames = 0
    private var scrollTiles = 0
    private var scrollEmptyTiles = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("facebench", false)) {
            Thread { dev.sabahat.photos.ml.FaceBench.run(this) }.start()
        }
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            showGrid()
        } else {
            requestPermissions(arrayOf(permission), 1)
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) showGrid()
    }

    override fun onStop() {
        super.onStop()
        loader?.saveColors()
    }

    private fun showGrid() {
        val span = intent.getIntExtra("span", 3).coerceIn(2, 6)
        val density = resources.displayMetrics.density
        val gap = (1.5f * density).roundToInt()
        val tilePx = resources.displayMetrics.widthPixels / span

        val real = PhotoRepository(contentResolver).loadImageIds()
        if (real.isEmpty()) { Log.e(TAG, "No photos on device"); return }
        val ids = LongArray(TARGET_COUNT) { real[it % real.size] }
        val pad = (span - ids.size % span) % span
        Log.i(TAG, "real=${real.size} shown=${ids.size} (cycled=${ids.size > real.size}) span=$span tile=${tilePx}px")

        val loader = ThumbnailLoader(this, tilePx).also { this.loader = it }
        val adapter = PhotoGridAdapter(ids, pad, loader, getColor(R.color.surface))
        val lm = GridLayoutManager(this, span)

        val rv = RecyclerView(this).apply {
            layoutManager = lm
            this.adapter = adapter
            setHasFixedSize(true)
            setItemViewCacheSize(span * 2)
            setBackgroundColor(getColor(R.color.background))
            addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(out: Rect, v: View, p: RecyclerView, s: RecyclerView.State) {
                    val pos = p.getChildAdapterPosition(v)
                    val col = pos % span
                    out.left = col * gap / span
                    out.right = gap - (col + 1) * gap / span
                    out.top = if (pos >= span) gap else 0
                }
            })
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dy == 0) return
                    // Spike metric: tiles still showing no bitmap (average colour only) while scrolling.
                    for (i in 0 until rv.childCount) {
                        val c = rv.getChildAt(i) as SquareImageView
                        if (c.visibility == View.VISIBLE) {
                            scrollTiles++
                            if (c.drawable == null) scrollEmptyTiles++
                        }
                    }
                    scrollFrames++
                    val first = lm.findFirstVisibleItemPosition()
                    val last = lm.findLastVisibleItemPosition()
                    val window = span * PRELOAD_ROWS
                    val range = if (dy > 0) (last + 1)..(last + window) else (first - window) until first
                    loader.setPreload(range.mapNotNull { p -> if (p in 0 until adapter.itemCount) adapter.idAt(p) else null })
                }

                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state != RecyclerView.SCROLL_STATE_IDLE) return
                    val pct = if (scrollTiles == 0) 0f else 100f * scrollEmptyTiles / scrollTiles
                    Log.i(TAG, "scroll: frames=$scrollFrames emptyTileShare=${"%.1f".format(pct)}%")
                    scrollFrames = 0; scrollTiles = 0; scrollEmptyTiles = 0
                    rv.postDelayed({
                        var empty = 0
                        var visible = 0
                        for (i in 0 until rv.childCount) {
                            val c = rv.getChildAt(i) as SquareImageView
                            if (c.visibility == View.VISIBLE) {
                                visible++
                                if (c.drawable == null) empty++
                            }
                        }
                        Log.i(TAG, "idle: emptyTiles=$empty/$visible ${loader.summary()}")
                    }, 400)
                }
            })
        }
        setContentView(rv)
        rv.post { rv.scrollToPosition(adapter.itemCount - 1) }
    }

    private companion object {
        const val TAG = "GridSpike"
        const val TARGET_COUNT = 10_000
        const val PRELOAD_ROWS = 4
    }
}
