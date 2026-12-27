package dev.sabahat.photos.ui.viewer

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import dev.sabahat.photos.ui.AppShell

/**
 * Test only (adb ... --ez zoomdemo true): pinches the grid, then opens the newest photo and zooms, with real touch events, because two-finger
 * input cannot be injected over adb. Logs the zoom after each step under the tag ZoomDemo.
 */
class ZoomDemo(private val shell: AppShell) {
    private var at = 0L

    fun run() {
        val x = shell.width / 2f
        val y = shell.height * 0.45f
        val grid = shell.context.getSharedPreferences("grid", 0)
        fun gridStep(name: String, path: List<FloatArray>) {
            shell.postDelayed({ fingers(shell, path) }, at)
            shell.postDelayed({ Log.i("ZoomDemo", "$name: columns=${grid.getInt("span", 0)}") }, at + 1800)
            at += 2000
        }
        gridStep("grid, fingers 200 to 100 px", List(20) { i -> floatArrayOf(x, y - 100 + i * 2.6f, x, y + 100 - i * 2.6f) })
        gridStep("grid, fingers 100 to 300 px", List(20) { i -> floatArrayOf(x, y - 50 - i * 5.3f, x, y + 50 + i * 5.3f) })
        shell.postDelayed({ viewerSteps(x, y) }, at)
    }

    private fun viewerSteps(x: Float, y: Float) {
        at = 0
        shell.openViewer(shell.photos.ids, shell.photos.size - 1)
        val viewer = shell.getChildAt(shell.childCount - 1) as ViewerScreen
        fun step(name: String, wait: Long, block: () -> Unit) {
            at += wait
            shell.postDelayed({ block(); shell.postDelayed({ Log.i("ZoomDemo", "$name: ${viewer.state()}") }, 1000) }, at)
        }
        step("pinch out", 1000) { fingers(shell, List(20) { i -> floatArrayOf(x - 100 - i * 10, y, x + 100 + i * 10, y) }) }
        step("drag right", 2500) { fingers(shell, List(12) { i -> floatArrayOf(x - 200 + i * 15, y) }) }
        step("pinch in", 2500) { fingers(shell, List(20) { i -> floatArrayOf(x - 300 + i * 13, y, x + 300 - i * 13, y) }) }
        step("double tap", 2500) { tapTwice(x, y) }
        step("zoomed: swipe to the edge", 2500) { fingers(shell, List(10) { i -> floatArrayOf(x - 300 + i * 70, y) }) }
        step("zoomed: swipe again turns the page", 2500) { fingers(shell, List(10) { i -> floatArrayOf(x - 300 + i * 70, y) }) }
        step("double tap here", 2500) { tapTwice(x, y) }
        step("double tap zooms out", 2500) { tapTwice(x, y) }
    }

    private fun tapTwice(x: Float, y: Float) {
        fingers(shell, List(2) { floatArrayOf(x, y) })
        shell.postDelayed({ fingers(shell, List(2) { floatArrayOf(x, y) }) }, 120)
    }

    /** [path]: x, y of each finger per 16 ms. */
    private fun fingers(v: View, path: List<FloatArray>) {
        val down = SystemClock.uptimeMillis()
        val n = path[0].size / 2
        val props = Array(n) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        fun send(action: Int, p: FloatArray, count: Int) {
            val coords = Array(n) { MotionEvent.PointerCoords().apply { x = p[it * 2]; y = p[it * 2 + 1]; pressure = 1f; size = 1f } }
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, count, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, path[0], 1)
        if (n > 1) send(MotionEvent.ACTION_POINTER_DOWN or second, path[0], 2)
        path.forEachIndexed { i, p -> v.postDelayed({ send(MotionEvent.ACTION_MOVE, p, n) }, 16L * (i + 1)) }
        v.postDelayed({
            if (n > 1) send(MotionEvent.ACTION_POINTER_UP or second, path.last(), 2)
            send(MotionEvent.ACTION_UP, path.last(), 1)
        }, 16L * (path.size + 1))
    }
}
