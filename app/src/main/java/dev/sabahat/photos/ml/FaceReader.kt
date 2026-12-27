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
 * Finds faces (YuNet, on the picture at 640 px, D-79) and describes each (EdgeFace-XS on a 112 px crop aligned at
 * eyes, nose and corners of the mouth, averaged with its mirror image). One thread only.
 */
class FaceReader(context: Context) : Closeable {
    private class Found(val score: Float, val box: FloatArray, val points: FloatArray)

    private val finder = interpreter(FaceModel.FINDER.file(context))
    private val matcher = interpreter(FaceModel.MATCHER.file(context))
    private val finderIn = floats(FINDER_PX * FINDER_PX * 3)
    private val matcherIn = floats(CROP_PX * CROP_PX * 3)
    private val found = floats(CELLS * VALUES)
    private val look = Array(1) { FloatArray(matcher.getOutputTensor(0).shape()[1]) }
    private val pixels = IntArray(FINDER_PX * FINDER_PX)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** [picture] is upright, ARGB_8888, at most [MAX_SIDE] on its long side. */
    fun read(picture: Bitmap): List<Face> {
        val w = picture.width
        val h = picture.height
        val kept = ArrayList<Found>()
        detect(picture).sortedByDescending { it.score }.forEach { f -> if (kept.all { overlap(f.box, it.box) < SAME_FACE }) kept += f }
        return kept.mapNotNull { f ->
            val width = f.box[2] - f.box[0]
            if (width < MIN_FACE_PX) return@mapNotNull null
            val crop = align(picture, f.points) ?: return@mapNotNull null
            Face(f.box[0] / w, f.box[1] / h, width / w, (f.box[3] - f.box[1]) / h, f.score, width.roundToInt(), describe(crop))
        }
    }

    private fun detect(picture: Bitmap): List<Found> {
        val scale = FINDER_PX.toFloat() / max(picture.width, picture.height)
        val nw = (picture.width * scale).roundToInt().coerceIn(1, FINDER_PX)
        val nh = (picture.height * scale).roundToInt().coerceIn(1, FINDER_PX)
        val canvas = Bitmap.createBitmap(FINDER_PX, FINDER_PX, Bitmap.Config.ARGB_8888)
        canvas.eraseColor(0xFF000000.toInt())
        Canvas(canvas).drawBitmap(shrink(picture, nw, nh), null, Rect(0, 0, nw, nh), paint)
        canvas.getPixels(pixels, 0, FINDER_PX, 0, 0, FINDER_PX, FINDER_PX)
        canvas.recycle()
        finderIn.clear()
        for (p in pixels) { // this one takes blue, green, red from 0 to 255
            finderIn.put((p and 0xFF).toFloat())
            finderIn.put((p shr 8 and 0xFF).toFloat())
            finderIn.put((p shr 16 and 0xFF).toFloat())
        }
        finderIn.rewind()
        found.clear()
        finder.run(finderIn, found)

        val faces = ArrayList<Found>()
        var at = 0
        // Every value counts in cells: a fine grid for small faces, then coarser ones.
        for (cell in intArrayOf(8, 16, 32)) for (row in 0 until FINDER_PX / cell) for (column in 0 until FINDER_PX / cell) {
            val i = at
            at += VALUES
            val score = found.get(i)
            if (score < SCORE_MIN) continue
            fun x(v: Float) = (column + v) * cell / scale
            fun y(v: Float) = (row + v) * cell / scale
            val cx = found.get(i + 1)
            val cy = found.get(i + 2)
            val w = exp(found.get(i + 3)) / 2
            val h = exp(found.get(i + 4)) / 2
            faces += Found(score, floatArrayOf(x(cx - w), y(cy - h), x(cx + w), y(cy + h)), FloatArray(10) { n -> found.get(i + 5 + n).let { if (n % 2 == 0) x(it) else y(it) } })
        }
        return faces
    }

    /** Halving first keeps a large picture from turning to noise. */
    private fun shrink(picture: Bitmap, w: Int, h: Int): Bitmap {
        var b = picture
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
        private const val SCORE_MIN = 0.6f // weaker ones never join anybody (D-74)
        private const val SAME_FACE = 0.3f
        private const val FINDER_PX = 640
        private const val CROP_PX = 112
        private const val CELLS = 80 * 80 + 40 * 40 + 20 * 20
        private const val VALUES = 15 // score, box, five points
        private val TEMPLATE = floatArrayOf(38.29f, 51.70f, 73.53f, 51.50f, 56.03f, 71.74f, 41.55f, 92.37f, 70.73f, 92.20f)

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

        /** The matcher takes RGB from -1 to 1. */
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
