package dev.sabahat.photos.ml

import android.content.Context
import android.os.SystemClock
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.io.FileInputStream
import java.io.File

/** M0.2 spike: time model load and per-face inference on this device. Models are read from filesDir/models. */
object FaceBench {
    private const val TAG = "FaceSpike"

    fun run(context: Context) {
        val dir = File(context.getExternalFilesDir(null), "models").also { it.mkdirs() }
        val files = dir.listFiles { f -> f.name.endsWith(".tflite") }?.sortedBy { it.name }.orEmpty()
        if (files.isEmpty()) { Log.e(TAG, "No models in $dir"); return }
        for (f in files) {
            for (threads in intArrayOf(1, 4)) {
                try { bench(f, threads) } catch (e: Throwable) { Log.e(TAG, "${f.name} threads=$threads failed: $e") }
            }
        }
        Log.i(TAG, "done")
    }

    private fun map(f: File): ByteBuffer = FileInputStream(f).channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, f.length()) }

    private fun bench(f: File, threads: Int) {
        val t0 = SystemClock.elapsedRealtime()
        val interp = Interpreter(map(f), Interpreter.Options().setNumThreads(threads))
        val loadMs = SystemClock.elapsedRealtime() - t0
        val inShape = interp.getInputTensor(0).shape()
        val n = inShape.fold(1) { a, b -> a * b }
        val input = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
        val rnd = java.util.Random(1)
        repeat(n) { input.putFloat(rnd.nextFloat() * 2f - 1f) }
        val outputs = HashMap<Int, Any>()
        for (i in 0 until interp.outputTensorCount) {
            val s = interp.getOutputTensor(i).shape()
            outputs[i] = java.lang.reflect.Array.newInstance(Float::class.javaPrimitiveType, *s)
        }
        fun once() { input.rewind(); interp.runForMultipleInputsOutputs(arrayOf(input), outputs) }
        repeat(10) { once() }
        val times = DoubleArray(100) { val s = SystemClock.elapsedRealtimeNanos(); once(); (SystemClock.elapsedRealtimeNanos() - s) / 1e6 }
        times.sort()
        Log.i(TAG, "%s threads=%d size=%.2fMB load=%dms p50=%.1fms p90=%.1fms".format(
            f.name, threads, f.length() / 1e6, loadMs, times[50], times[90]))
        interp.close()
    }
}
