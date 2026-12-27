package dev.sabahat.photos.ui.viewer

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import dev.sabahat.photos.R
import dev.sabahat.photos.data.photoUri
import dev.sabahat.photos.ui.*
import kotlin.math.min

/**
 * Plays the video of the current page exactly on top of its still picture and follows its zoom ([follow]).
 * [bar] is the seek row. [onPlaying] tells when it starts, pauses or ends, so the controls can hide and return.
 */
class VideoLayer(context: Context, private val onPlaying: (Boolean) -> Unit, private val onFail: () -> Unit) : FrameLayout(context) {
    private var player: MediaPlayer? = null
    private var texture: TextureView? = null
    private var prepared = false
    private var id = -1L
    private var zoom = 1f
    private var cx = 0f
    private var cy = 0f
    var seeking = false
        private set
    val isPlaying get() = prepared && player?.isPlaying == true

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
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser && prepared) { player?.seekTo(p.toLong(), MediaPlayer.SEEK_CLOSEST); now.text = clock(p) }
            }
            override fun onStartTrackingTouch(s: SeekBar) { seeking = true }
            override fun onStopTrackingTouch(s: SeekBar) { seeking = false; if (isPlaying) onPlaying(true) }
        })
    }
    val bar = context.row {
        visibility = View.GONE
        addView(now, lp(WRAP, WRAP, start = 16)); addView(seek, lp(0, 48, 1f)); addView(total, lp(WRAP, WRAP, end = 16))
    }
    private val tick = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (isPlaying && !seeking) { seek.progress = p.currentPosition; now.text = clock(p.currentPosition) }
            postDelayed(this, 200)
        }
    }
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(sound)
        .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) post(::pause) }.build()

    init { addView(button, LayoutParams(dp(72), dp(72), Gravity.CENTER)) }

    /** Another page. Null: not a video. */
    fun show(videoId: Long?) {
        if (videoId == id && player != null) return // the page only settled again
        stop()
        zoom = 1f; cx = 0f; cy = 0f
        id = videoId ?: -1L
        visibility = if (videoId == null) View.GONE else View.VISIBLE
    }

    fun setChrome(on: Boolean) { button.visibility = if (on || !isPlaying) View.VISIBLE else View.INVISIBLE }

    /** The still picture underneath was zoomed or moved: put the video in the same place. */
    fun follow(zoom: Float, cx: Float, cy: Float) {
        this.zoom = zoom; this.cx = cx; this.cy = cy
        place()
    }

    /** The picture showing now, for the closing animation. */
    fun frame(): Bitmap? = if (prepared) player?.let { p -> texture?.takeIf { it.isAvailable }?.getBitmap(p.videoWidth.coerceIn(1, 1280), (p.videoHeight * (p.videoWidth.coerceIn(1, 1280) / p.videoWidth.toFloat())).toInt().coerceAtLeast(1)) } else null

    private fun place() {
        val p = player ?: return
        val t = texture ?: return
        if (!prepared || t.width == 0 || p.videoWidth == 0) return
        val w = t.width.toFloat()
        val h = t.height.toFloat()
        val s = min(w / p.videoWidth, h / p.videoHeight) * zoom
        t.setTransform(Matrix().apply { // the texture is stretched over the whole view to begin with
            setScale(p.videoWidth * s / w, p.videoHeight * s / h)
            postTranslate((w - p.videoWidth * s) / 2 + cx, (h - p.videoHeight * s) / 2 + cy)
        })
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); post(::place) }

    private fun toggle() {
        when {
            player == null -> open()
            isPlaying -> pause()
            prepared -> start()
        }
    }

    private fun pause() {
        if (!isPlaying) return
        player?.pause()
        setIcon(false)
        onPlaying(false)
    }

    private fun start() {
        audio.requestAudioFocus(focus)
        player?.start()
        setIcon(true)
        onPlaying(true)
    }

    private fun open() {
        val p = MediaPlayer()
        player = p
        val t = TextureView(context)
        texture = t
        t.isOpaque = false // the still picture shows until the first frame is there
        t.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                if (player !== p) return
                try {
                    p.setSurface(Surface(st))
                    p.setAudioAttributes(sound)
                    p.setDataSource(context, photoUri(id))
                    p.setOnPreparedListener {
                        prepared = true
                        seek.max = p.duration; seek.progress = 0; total.text = clock(p.duration)
                        bar.visibility = View.VISIBLE
                        place(); start(); post(tick)
                    }
                    p.setOnCompletionListener { stop(); onPlaying(false) }
                    p.setOnErrorListener { _, _, _ -> fail(); true }
                    p.prepareAsync()
                } catch (_: Exception) { fail() }
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = place()
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        addView(t, 0, LayoutParams(MATCH, MATCH))
    }

    private fun fail() { stop(); onPlaying(false); onFail() }

    fun stop() {
        removeCallbacks(tick)
        if (player != null) audio.abandonAudioFocusRequest(focus)
        prepared = false
        seeking = false
        player?.release()
        player = null
        texture?.let(::removeView)
        texture = null
        bar.visibility = View.GONE
        button.visibility = View.VISIBLE
        setIcon(false)
    }

    /** Another app is in front. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) pause()
    }

    private fun setIcon(playing: Boolean) {
        keepScreenOn = playing
        button.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        button.contentDescription = context.getString(if (playing) R.string.pause else R.string.play)
    }

    private fun clock(ms: Int) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
}
