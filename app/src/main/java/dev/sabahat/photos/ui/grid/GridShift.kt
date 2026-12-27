package dev.sabahat.photos.ui.grid

import android.animation.ValueAnimator
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.floor

/**
 * Animates the visible tiles after the photo list changed. The grid is already laid out for the new list; each
 * tile starts where it was and flows along the rows, like text, to where it is. New photos grow in. Only visible
 * tiles move (translation, scale, alpha), so it costs nothing per photo in the library.
 */
class GridShift(private val rv: RecyclerView) {
    /**
     * One tile, now at adapter position [cell]. [from] is how many cells before (negative) or after its new place
     * it starts; null for a photo that was not there.
     */
    class Tile(val view: SquareImageView, val cell: Int, val from: Int?)

    private var tiles: List<Tile> = emptyList()
    private var spring: SpringAnimation? = null
    private var span = 1
    private var pitch = 0
    private var gap = 0
    private var dy = 0f

    /** [dy] is the part of the vertical start offset that is not a whole row. */
    fun start(tiles: List<Tile>, span: Int, pitch: Int, gap: Int, dy: Float) {
        finish()
        if (tiles.isEmpty() || !ValueAnimator.areAnimatorsEnabled()) return // "Remove animations" is on
        this.tiles = tiles
        this.span = span
        this.pitch = pitch
        this.gap = gap
        this.dy = dy
        show(0f) // the first frame must already look like the old grid
        spring = SpringAnimation(FloatValueHolder(0f)).apply {
            spring = SpringForce(1f).setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY).setStiffness(STIFFNESS)
            setMinimumVisibleChange(0.002f)
            addUpdateListener { _, p, _ -> show(p) }
            addEndListener { _, canceled, _, _ -> if (!canceled) finish() }
            start()
        }
    }

    /** Jump to the end. */
    fun finish() {
        spring?.cancel()
        spring = null
        if (tiles.isEmpty()) return
        tiles.forEach { it.view.resetTransform() }
        tiles = emptyList()
        rv.invalidate()
    }

    private fun show(p: Float) {
        val rowWidth = (rv.width + gap).toFloat()
        val cellWidth = rowWidth / span
        for (t in tiles) {
            val v = t.view
            if (rv.getChildAdapterPosition(v) != t.cell) continue // recycled for another photo meanwhile
            val from = t.from
            if (from == null) {
                v.pivotX = v.width / 2f; v.pivotY = v.height / 2f
                v.scaleX = NEW_SCALE + (1f - NEW_SCALE) * p
                v.scaleY = v.scaleX
                v.alpha = p.coerceIn(0f, 1f)
                continue
            }
            val along = (t.cell + from * (1f - p)) * cellWidth
            val row = floor((along + 0.5f) / rowWidth)
            val x = along - row * rowWidth
            v.translationX = x - t.cell % span * cellWidth
            v.translationY = (row - t.cell / span) * pitch + dy * (1f - p)
            v.wraps = x + cellWidth - gap > rv.width + 1f
        }
        rv.invalidate() // the second copy of a cut-off tile is drawn by the RecyclerView itself
    }

    private companion object {
        const val STIFFNESS = 320f
        const val NEW_SCALE = 0.6f
    }
}
