package dev.sabahat.photos.ui

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import dev.sabahat.photos.R

/** Placeholder entry point. Real screens are added one at a time (see docs/ROADMAP.md). */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { setText(R.string.app_name) })
    }
}
