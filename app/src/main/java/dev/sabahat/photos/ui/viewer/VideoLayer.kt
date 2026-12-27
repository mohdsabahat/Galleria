package dev.sabahat.photos.ui.viewer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.VideoView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.photoUri
import dev.sabahat.photos.ui.*

/** Plays the video of the current page on top of its still picture, with Android's own player. [bar] is the seek row. */
class VideoLayer(context: Context, private val onFail: () -> Unit) : FrameLayout(context) {
    private var video: VideoView? = null
    private var id = -1L
    private val button = context.iconButton(R.drawable.ic_play, context.getString(R.string.play), Color.WHITE) { toggle() }.apply {
        background = context.ripple(context.rounded(0x99000000.toInt(), 36), 36)
        scaleType = ImageView.ScaleType.CENTER
    }
    private val now = context.label("0:00", 12, Color.WHITE)
    private val total = context.label("", 12, Color.WHITE)
    private val seek = SeekBar(context).apply {
        progressTintList = ColorStateList.valueOf(Color.WHITE)
        thumbTintList = progressTintList
        contentDescription = context.getString(R.string.position)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) { video?.seekTo(p); now.text = clock(p) } }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
    }
    val bar = context.row {
        visibility = View.GONE
        addView(now, lp(WRAP, WRAP, start = 16)); addView(seek, lp(0, 48, 1f)); addView(total, lp(WRAP, WRAP, end = 16))
    }
    private val tick = object : Runnable {
        override fun run() {
            val v = video ?: return
            if (v.isPlaying) { seek.progress = v.currentPosition; now.text = clock(v.currentPosition) }
            postDelayed(this, 200)
        }
    }

    init { addView(button, LayoutParams(dp(72), dp(72), Gravity.CENTER)) }

    /** Another page. [video] null: not a video. */
    fun show(videoId: Long?) {
        stop()
        id = videoId ?: -1L
        visibility = if (videoId == null) View.GONE else View.VISIBLE
    }

    fun setChrome(on: Boolean) { button.visibility = if (on || video?.isPlaying != true) View.VISIBLE else View.INVISIBLE }

    private fun toggle() {
        val v = video
        when {
            v == null -> play()
            v.isPlaying -> { v.pause(); setIcon(false) }
            else -> { v.start(); setIcon(true) }
        }
    }

    private fun play() {
        val v = VideoView(context)
        video = v
        addView(v, 0, LayoutParams(MATCH, MATCH, Gravity.CENTER))
        v.setOnPreparedListener {
            seek.max = v.duration; seek.progress = 0; total.text = clock(v.duration)
            bar.visibility = View.VISIBLE
            v.start(); setIcon(true); post(tick)
        }
        v.setOnCompletionListener { stop() }
        v.setOnErrorListener { _, _, _ -> stop(); onFail(); true }
        v.setVideoURI(photoUri(id))
    }

    fun stop() {
        removeCallbacks(tick)
        video?.let { it.stopPlayback(); removeView(it) }
        video = null
        bar.visibility = View.GONE
        button.visibility = View.VISIBLE
        setIcon(false)
    }

    private fun setIcon(playing: Boolean) {
        button.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        button.contentDescription = context.getString(if (playing) R.string.pause else R.string.play)
    }

    private fun clock(ms: Int) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
}
