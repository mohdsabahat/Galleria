package dev.sabahat.photos.ui.grid

import android.content.Context
import android.widget.ImageView

class SquareImageView(context: Context) : ImageView(context) {
    init { scaleType = ScaleType.CENTER_CROP }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
}
