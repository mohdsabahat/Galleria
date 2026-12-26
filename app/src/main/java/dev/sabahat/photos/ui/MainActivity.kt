package dev.sabahat.photos.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.sabahat.photos.R
import dev.sabahat.photos.data.PhotoRepository
import dev.sabahat.photos.ui.grid.GalleryView

/**
 * Entry point. Extras for testing: span (int), stress (boolean: repeat photos up to 10,000), pinchdemo (boolean), facebench (boolean).
 */
class MainActivity : Activity() {
    private var gallery: GalleryView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // The header scrim is always dark, so status bar icons are always white.
        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = false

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
        gallery?.onStop()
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
                gallery = GalleryView(this, photos, span, stress, intent.getBooleanExtra("pinchdemo", false)).also { setContentView(it) }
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
