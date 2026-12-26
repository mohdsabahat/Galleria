package dev.sabahat.photos.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import androidx.core.view.WindowCompat
import dev.sabahat.photos.R
import dev.sabahat.photos.data.PhotoRepository
import dev.sabahat.photos.data.ThumbnailLoader
import dev.sabahat.photos.ui.grid.GalleryView
import dev.sabahat.photos.ui.viewer.ZoomDemo

/**
 * Entry point. Extras for testing: span (int), stress (boolean: repeat photos up to 10,000), pinchdemo (boolean), zoomdemo (boolean), facebench (boolean).
 */
class MainActivity : Activity() {
    private var shell: AppShell? = null

    /** The Appearance setting: System, Light or Dark. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val theme = base.getSharedPreferences("ui", MODE_PRIVATE).getInt(AppShell.PREF_THEME, 0)
        if (theme != 0) applyOverrideConfiguration(Configuration().apply {
            uiMode = if (theme == 1) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES
        })
    }

    @Deprecated("Predictive back comes with M7.1")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (shell?.back() != true) super.onBackPressed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        if (intent.getBooleanExtra("facebench", false)) {
            Thread { dev.sabahat.photos.ml.FaceBench.run(this) }.start()
        }
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            showGallery()
        } else {
            requestPermissions(arrayOf(permission), 1)
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) showGallery() else showMessage(R.string.permission_needed)
    }

    override fun onStop() {
        super.onStop()
        shell?.loader?.saveColors()
    }

    private fun showGallery() {
        Thread {
            var photos = PhotoRepository(contentResolver).load()
            val stress = intent.getBooleanExtra("stress", false)
            if (stress && photos.size > 0) photos = photos.cycled(10_000)
            val span = if (intent.hasExtra("span")) intent.getIntExtra("span", 3) else null
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (photos.size == 0) { showMessage(R.string.no_photos); return@runOnUiThread }
                val pinchDemo = intent.getBooleanExtra("pinchdemo", false)
                shell = AppShell(this, photos, ThumbnailLoader(this, 400)) { GalleryView(it, span, stress, pinchDemo) }.also { setContentView(it) }
                if (intent.getBooleanExtra("zoomdemo", false)) shell?.let { s -> s.postDelayed({ ZoomDemo(s).run() }, 1000) }
            }
        }.start()
    }

    private fun showMessage(res: Int) {
        setContentView(TextView(this).apply {
            setText(res)
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setPadding(48, 48, 48, 48)
        })
    }
}
