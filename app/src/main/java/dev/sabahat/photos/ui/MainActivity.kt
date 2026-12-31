package dev.sabahat.photos.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import androidx.core.view.WindowCompat
import dev.sabahat.photos.R
import dev.sabahat.photos.data.FaceCrops
import dev.sabahat.photos.data.IndexJob
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.data.PhotoLibrary
import dev.sabahat.photos.data.Photos
import dev.sabahat.photos.data.ThumbnailLoader
import dev.sabahat.photos.ui.grid.GalleryView
import dev.sabahat.photos.ui.viewer.ZoomDemo

/**
 * Entry point. Extras for testing: span (int), stress (boolean: repeat photos up to 10,000), pinchdemo (boolean), zoomdemo (boolean), mosaic (boolean: colours instead of photos, for screenshots), facebench (boolean).
 */
class MainActivity : Activity() {
    private var shell: AppShell? = null
    private var library: PhotoLibrary? = null
    private val loader by lazy { ThumbnailLoader(this, 400) }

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
        val video = Manifest.permission.READ_MEDIA_VIDEO
        Indexer.init(this)
        val location = Manifest.permission.ACCESS_MEDIA_LOCATION // for the places; usually granted without a question
        val also = if (Build.VERSION.SDK_INT >= 33) arrayOf(video, location) else arrayOf(location)
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            showGallery()
            // Installed before videos and places: the missing permissions, asked once.
            val prefs = getSharedPreferences("ui", MODE_PRIVATE)
            val missing = also.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty() && !prefs.getBoolean("asked_places", false)) {
                prefs.edit().putBoolean("asked_places", true).apply()
                requestPermissions(missing.toTypedArray(), 2)
            }
        } else {
            requestPermissions(arrayOf(permission, *also), 1)
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        val granted = results.firstOrNull() == PackageManager.PERMISSION_GRANTED
        Indexer.poke()
        if (code != 1) shell?.actions?.onResult(code, granted)
        else if (granted) showGallery() else showMessage(R.string.permission_needed)
    }

    @Deprecated("Plain Activity: no result launchers")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        shell?.actions?.onResult(code, result == RESULT_OK, data?.data)
    }

    override fun onStart() {
        super.onStart()
        library?.start()
        Indexer.colors = loader::addColor
        if (library != null) Indexer.appShown()
    }

    override fun onStop() {
        super.onStop()
        library?.stop()
        shell?.loader?.saveColors()
        Indexer.appHidden()
        if (library != null && !Indexer.paused) IndexJob.schedule(this)
    }

    override fun onDestroy() {
        library?.close()
        super.onDestroy()
    }

    private fun showGallery() {
        library = PhotoLibrary(contentResolver, loader::prime, ::show).also { it.start() }
        Indexer.colors = loader::addColor
        Indexer.appShown()
    }

    /** The first list builds the app; later ones update it. */
    private fun show(loaded: Photos) {
        if (isDestroyed) return
        Indexer.poke()
        val stress = intent.getBooleanExtra("stress", false)
        shell?.let { if (!stress) it.updatePhotos(loaded); return }
        if (loaded.size == 0) { showMessage(R.string.no_photos); return }
        val photos = if (stress) loaded.cycled(10_000) else loaded
        val span = if (intent.hasExtra("span")) intent.getIntExtra("span", 3) else null
        val pinchDemo = intent.getBooleanExtra("pinchdemo", false)
        loader.mosaic = intent.getBooleanExtra("mosaic", false)
        FaceCrops.mosaic = loader.mosaic
        val s = AppShell(this, photos, loader) { GalleryView(it, span, stress, pinchDemo) }
        shell = s
        setContentView(s)
        if (intent.action == Intent.ACTION_MAIN) s.postDelayed({ if (!isDestroyed) s.suggestUpdate() }, 2500) // after the first pictures
        if (intent.getBooleanExtra("zoomdemo", false)) s.postDelayed({ ZoomDemo(s).run() }, 1000)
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
