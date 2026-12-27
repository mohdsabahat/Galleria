package dev.sabahat.photos.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One face: the box as parts of the picture, the detector's score, the width in pixels and what it looks like. */
class Face(val x: Float, val y: Float, val w: Float, val h: Float, val score: Float, val widthPx: Int, val look: FloatArray)

/**
 * Finds faces (BlazeFace, short range, on the whole picture and on 2 × 2 overlapping tiles) and describes each
 * (EdgeFace-XS on a 112 px crop aligned at eyes, nose and mouth, averaged with its mirror image).
 * A port of tools/faces/detect_align.py and embed_cache.py, so that the tuned grouping (D-19) still holds.
 * One thread only.
 */
class FaceReader(context: Context) : Closeable {
    private class Found(val score: Float, val box: FloatArray, val points: FloatArray)

    private val finder = interpreter(FaceModel.FINDER.file(context))
    private val matcher = interpreter(FaceModel.MATCHER.file(context))
    private val finderIn = floats(FINDER_PX * FINDER_PX * 3)
    private val matcherIn = floats(CROP_PX * CROP_PX * 3)
    private val boxes = Array(1) { Array(ANCHORS) { FloatArray(16) } }
    private val scores = Array(1) { Array(ANCHORS) { FloatArray(1) } }
    private val boxOutput = finder.getOutputIndex("regressors")
    private val scoreOutput = finder.getOutputIndex("classificators")
    private val look = Array(1) { FloatArray(matcher.getOutputTensor(0).shape()[1]) }
    private val anchors = anchors()
    private val pixels = IntArray(FINDER_PX * FINDER_PX)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** [picture] is upright, ARGB_8888, at most [MAX_SIDE] on its long side. */
    fun read(picture: Bitmap): List<Face> {
        val w = picture.width
        val h = picture.height
        val found = ArrayList<Found>()
        detect(picture, Rect(0, 0, w, h), found)
        val tw = (w * 0.6f).toInt()
        val th = (h * 0.6f).toInt()
        for (x in intArrayOf(0, w - tw)) for (y in intArrayOf(0, h - th)) detect(picture, Rect(x, y, x + tw, y + th), found)

        val kept = ArrayList<Found>()
        found.sortedByDescending { it.score }.forEach { f -> if (kept.all { overlap(f.box, it.box) < SAME_FACE }) kept += f }
        return kept.mapNotNull { f ->
            val width = f.box[2] - f.box[0]
            if (width < MIN_FACE_PX) return@mapNotNull null
            val crop = align(picture, f.points) ?: return@mapNotNull null
            Face(f.box[0] / w, f.box[1] / h, width / w, (f.box[3] - f.box[1]) / h, f.score, width.roundToInt(), describe(crop))
        }
    }

    private fun detect(picture: Bitmap, part: Rect, into: MutableList<Found>) {
        val scale = FINDER_PX.toFloat() / max(part.width(), part.height())
        val nw = (part.width() * scale).roundToInt().coerceAtLeast(1)
        val nh = (part.height() * scale).roundToInt().coerceAtLeast(1)
        val ox = (FINDER_PX - nw) / 2
        val oy = (FINDER_PX - nh) / 2
        val canvas = Bitmap.createBitmap(FINDER_PX, FINDER_PX, Bitmap.Config.ARGB_8888)
        canvas.eraseColor(0xFF000000.toInt())
        Canvas(canvas).drawBitmap(shrink(picture, part, nw, nh), null, Rect(ox, oy, ox + nw, oy + nh), paint)
        canvas.getPixels(pixels, 0, FINDER_PX, 0, 0, FINDER_PX, FINDER_PX)
        finderIn.clear()
        for (p in pixels) put(finderIn, p)
        finderIn.rewind()
        finder.runForMultipleInputsOutputs(arrayOf<Any>(finderIn), mapOf<Int, Any>(boxOutput to boxes, scoreOutput to scores))

        fun x(v: Float) = (v * FINDER_PX - ox) / scale + part.left
        fun y(v: Float) = (v * FINDER_PX - oy) / scale + part.top
        for (i in 0 until ANCHORS) {
            val score = (1 / (1 + exp(-scores[0][i][0].coerceIn(-100f, 100f).toDouble()))).toFloat()
            if (score <= SCORE_MIN) continue
            val r = boxes[0][i]
            val ax = anchors[i * 2]
            val ay = anchors[i * 2 + 1]
            val cx = r[0] / FINDER_PX + ax
            val cy = r[1] / FINDER_PX + ay
            val bw = r[2] / FINDER_PX
            val bh = r[3] / FINDER_PX
            // Right eye, left eye, nose, mouth.
            val points = FloatArray(8) { n -> if (n % 2 == 0) x(r[4 + n] / FINDER_PX + ax) else y(r[4 + n] / FINDER_PX + ay) }
            into += Found(score, floatArrayOf(x(cx - bw / 2), y(cy - bh / 2), x(cx + bw / 2), y(cy + bh / 2)), points)
        }
    }

    /** Halving first keeps a large picture from turning to noise at 128 px. */
    private fun shrink(picture: Bitmap, part: Rect, w: Int, h: Int): Bitmap {
        var b = Bitmap.createBitmap(picture, part.left, part.top, part.width(), part.height())
        while (b.width >= w * 2 && b.height >= h * 2) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        return b
    }

    /** Turn, size and move the face so that eyes, nose and mouth sit where the matcher expects them. */
    private fun align(picture: Bitmap, from: FloatArray): Bitmap? {
        val (a, b, tx, ty) = similarity(from, TEMPLATE) ?: return null
        val crop = Bitmap.createBitmap(CROP_PX, CROP_PX, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply { setValues(floatArrayOf(a, -b, tx, b, a, ty, 0f, 0f, 1f)) }
        Canvas(crop).drawBitmap(picture, m, paint)
        return crop
    }

    private fun describe(crop: Bitmap): FloatArray {
        val p = IntArray(CROP_PX * CROP_PX)
        crop.getPixels(p, 0, CROP_PX, 0, 0, CROP_PX, CROP_PX)
        val sum = FloatArray(look[0].size)
        for (mirrored in booleanArrayOf(false, true)) {
            matcherIn.clear()
            for (y in 0 until CROP_PX) for (x in 0 until CROP_PX) put(matcherIn, p[y * CROP_PX + if (mirrored) CROP_PX - 1 - x else x])
            matcherIn.rewind()
            matcher.run(matcherIn, look)
            val one = unit(look[0].copyOf())
            for (i in sum.indices) sum[i] += one[i]
        }
        return unit(sum)
    }

    override fun close() {
        finder.close()
        matcher.close()
    }

    companion object {
        /** Photos are read at this size: big enough for a face in a group, small enough to be quick. */
        const val MAX_SIDE = 2000
        private const val MIN_FACE_PX = 40
        private const val SCORE_MIN = 0.5f
        private const val SAME_FACE = 0.3f
        private const val FINDER_PX = 128
        private const val CROP_PX = 112
        private const val ANCHORS = 896
        private val TEMPLATE = floatArrayOf(38.29f, 51.70f, 73.53f, 51.50f, 56.03f, 71.74f, 56.00f, 92.37f)

        /** 16 × 16 × 2 and 8 × 8 × 6 cell centres, as x, y pairs. */
        private fun anchors(): FloatArray {
            val a = FloatArray(ANCHORS * 2)
            var i = 0
            for ((grid, each) in listOf(16 to 2, 8 to 6)) for (y in 0 until grid) for (x in 0 until grid) repeat(each) {
                a[i++] = (x + 0.5f) / grid
                a[i++] = (y + 0.5f) / grid
            }
            return a
        }

        /**
         * The turn, size and shift that bring the points [from] (x, y pairs) closest to [to]:
         * x' = a·x − b·y + tx, y' = b·x + a·y + ty. Null when the points are all in one place.
         */
        private fun similarity(from: FloatArray, to: FloatArray): FloatArray? {
            val n = from.size / 2
            var fx = 0f; var fy = 0f; var gx = 0f; var gy = 0f
            for (i in 0 until n) { fx += from[i * 2]; fy += from[i * 2 + 1]; gx += to[i * 2]; gy += to[i * 2 + 1] }
            fx /= n; fy /= n; gx /= n; gy /= n
            var same = 0f; var turned = 0f; var spread = 0f
            for (i in 0 until n) {
                val x = from[i * 2] - fx; val y = from[i * 2 + 1] - fy
                val u = to[i * 2] - gx; val v = to[i * 2 + 1] - gy
                same += x * u + y * v
                turned += x * v - y * u
                spread += x * x + y * y
            }
            if (spread < 1e-3f) return null
            val a = same / spread
            val b = turned / spread
            return floatArrayOf(a, b, gx - a * fx + b * fy, gy - b * fx - a * fy)
        }

        private fun overlap(a: FloatArray, b: FloatArray): Float {
            val inter = max(0f, min(a[2], b[2]) - max(a[0], b[0])) * max(0f, min(a[3], b[3]) - max(a[1], b[1]))
            return inter / ((a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter + 1e-9f)
        }

        private fun unit(v: FloatArray): FloatArray {
            var s = 0f
            for (x in v) s += x * x
            val length = sqrt(s).coerceAtLeast(1e-12f)
            for (i in v.indices) v[i] /= length
            return v
        }

        /** Both models take RGB from -1 to 1. */
        private fun put(to: FloatBuffer, pixel: Int) {
            to.put(((pixel shr 16 and 0xFF) - 127.5f) / 127.5f)
            to.put(((pixel shr 8 and 0xFF) - 127.5f) / 127.5f)
            to.put(((pixel and 0xFF) - 127.5f) / 127.5f)
        }

        private fun floats(n: Int) = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        // One thread each: faster than four for models this small (D-16), and it leaves the phone free.
        private fun interpreter(f: File) = Interpreter(
            FileInputStream(f).channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, f.length()) },
            Interpreter.Options().setNumThreads(1),
        )
    }
}
