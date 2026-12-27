package dev.sabahat.photos.ui.grid

import android.content.Context
import android.widget.ImageView

class SquareImageView(context: Context) : ImageView(context) {
    /** Exact height in px, or 0 for as high as wide. */
    var side = 0
        set(value) { if (field != value) { field = value; requestLayout() } }

    init { scaleType = ScaleType.CENTER_CROP }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        super.onMeasure(widthMeasureSpec, if (side > 0) MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY) else widthMeasureSpec)

    /** Cut off by the right edge while tiles flow: the rest is drawn on the next row. */
    var wraps = false

    fun resetTransform() {
        scaleX = 1f; scaleY = 1f
        translationX = 0f; translationY = 0f
        alpha = 1f
        wraps = false
    }
}
