package dev.sabahat.photos.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.Switch
import android.widget.TextView
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.data.PlaceNames
import dev.sabahat.photos.data.UpdateCheck
import dev.sabahat.photos.ml.FaceModel
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.people.PeopleScreen
import java.io.File

/** Four groups: how it looks, what it recognises, the owner's data, the app itself. */
class SettingsScreen(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.settings)) {
    private val backup = settingRow(R.drawable.ic_backup, context.getString(R.string.backup), lastBackup(shell)) { shell.push(BackupPage(shell)) }

    private val places = settingRow(R.drawable.ic_places, context.getString(R.string.place_names), "") { if (!PlaceNames.installed(context)) askForPlaces() }

    init {
        add(context.sectionTitle(context.getString(R.string.appearance)), top = 8)
        body.addView(context.choiceChips(resources.getStringArray(R.array.themes).toList(), shell.prefs.getInt(AppShell.PREF_THEME, 0)) {
            shell.prefs.edit().putInt(AppShell.PREF_THEME, it).commit()
            shell.restart()
        })
        fun toggle(pref: String) = Switch(context).apply {
            isChecked = shell.prefs.getBoolean(pref, false)
            isClickable = false
            background = null
            val tint = context.getColor(R.color.text)
            thumbTintList = android.content.res.ColorStateList.valueOf(tint)
            trackTintList = android.content.res.ColorStateList.valueOf(tint)
        }
        val grouping = toggle(PeopleScreen.PREF_GROUPING)
        fun row(v: View) = body.addView(v, body.lp(MATCH, WRAP))
        fun group(title: Int) = add(context.sectionTitle(context.getString(title)), top = 20, bottom = 4)
        group(R.string.people_and_places)
        row(settingRow(R.drawable.ic_people, context.getString(R.string.face_grouping), context.getString(R.string.stays_on_phone), grouping) {
            // Switching on without the models means a download, so that is asked first.
            if (!grouping.isChecked && !FaceModel.ready(context)) askToDownload(grouping) else {
                grouping.toggle()
                shell.prefs.edit().putBoolean(PeopleScreen.PREF_GROUPING, grouping.isChecked).apply()
                Indexer.poke()
                shell.refreshPeople()
            }
        })
        row(places)
        group(R.string.your_data)
        row(backup)
        row(settingRow(R.drawable.ic_storage, context.getString(R.string.storage), context.getString(R.string.storage_about)) { shell.push(StoragePage(shell)) })
        group(R.string.the_app)
        val updates = toggle(UpdateHint.PREF)
        row(settingRow(R.drawable.ic_download, context.getString(R.string.suggest_updates), context.getString(R.string.suggest_updates_short), updates) {
            updates.toggle()
            shell.prefs.edit().putBoolean(UpdateHint.PREF, updates.isChecked).apply()
        })
        row(settingRow(R.drawable.ic_code, context.getString(R.string.developer_mode), context.getString(R.string.developer_about)) { shell.push(DeveloperPage(shell)) })
        row(settingRow(R.drawable.ic_info, context.getString(R.string.about), context.getString(R.string.about_about)) { shell.push(AboutPage(shell)) })
        refresh()
    }

    override fun onShown() = refresh()

    private fun refresh() {
        line(backup).text = lastBackup(shell)
        val there = PlaceNames.installed(context)
        line(places).setText(if (there) R.string.installed else R.string.not_downloaded)
        (places as ViewGroup).getChildAt(2).visibility = if (there) View.GONE else View.VISIBLE
    }

    /** The second line of a row made by [settingRow]. */
    private fun line(row: View) = ((row as ViewGroup).getChildAt(1) as ViewGroup).value()

    private fun askForPlaces() = shell.push(Sheet(shell, context.getString(R.string.place_names)) { sheet ->
        addView(context.secondary(context.getString(R.string.place_names_about), 15), lp(MATCH, WRAP, start = 20, end = 20))
        lateinit var button: TextView
        button = context.button(context.getString(R.string.download)) {
            button.isEnabled = false
            button.setText(R.string.downloading)
            shell.downloadPlaces { shell.close(sheet); refresh() }
        }
        addView(button, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
    })

    private fun askToDownload(grouping: Switch) = shell.push(Sheet(shell, context.getString(R.string.group_by_face)) { sheet ->
        addView(context.secondary(context.getString(R.string.group_by_face_about), 15), lp(MATCH, WRAP, start = 20, end = 20))
        addView(context.secondary(context.getString(R.string.needs_download)), lp(MATCH, WRAP, start = 20, end = 20, top = 8))
        lateinit var button: TextView
        button = context.button(context.getString(R.string.download_and_turn_on)) {
            button.isEnabled = false
            button.setText(R.string.downloading)
            shell.turnOnFaces { ok ->
                grouping.isChecked = ok
                shell.close(sheet)
            }
        }
        addView(button, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
    })
}

/** Label on the left, value on the right. */
internal fun PageScreen.fact(name: String, value: String) = context.row {
    minimumHeight = dp(44)
    addView(context.label(name, 15), lp(0, WRAP, 1f))
    addView(context.label(value, 15, context.getColor(R.color.text_secondary)), lp(WRAP, WRAP, start = 12))
}

/** Text that can change, on the right of a [fact] row. */
private fun View.value() = (this as ViewGroup).getChildAt(1) as TextView

class StoragePage(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.storage)) {
    private val index = fact(context.getString(R.string.photo_index), "–")
    private val state = context.secondary("")
    private val pause = context.button(context.getString(R.string.pause_indexing), primary = false) { Indexer.paused = !Indexer.paused }
    private val faces = fact(context.getString(R.string.faces), "–")
    private val model = fact(context.getString(R.string.face_model), "–")
    private val cache = fact(context.getString(R.string.cache), "–")
    private val tell = { show() }

    init {
        fun group(title: Int, top: Int = 20) = add(context.sectionTitle(context.getString(title)), top = top, bottom = 4)
        group(R.string.reading_photos, top = 8)
        add(index)
        add(state)
        add(pause, top = 8, bottom = 8)
        add(faces)
        group(R.string.downloads)
        add(model)
        add(fact(context.getString(R.string.place_names), context.getString(if (PlaceNames.installed(context)) R.string.installed else R.string.not_downloaded)))
        group(R.string.temporary_files)
        add(cache)
        add(context.secondary(context.getString(R.string.cache_about)))
        add(context.button(context.getString(R.string.clear_cache), primary = false) { measure(clear = true) }, top = 12)
        measure()
        Indexer.listener = tell
        show()
    }

    private fun show() {
        val s = Indexer.status()
        val c = s.counts
        val ready = FaceModel.ready(context)
        index.value().text = context.getString(R.string.done_of, c.done, c.total)
        val finished = c.done >= c.total
        state.setText(
            when {
                s.paused -> R.string.index_paused
                finished && s.facesWanted && !ready -> R.string.index_no_model
                finished -> R.string.index_done
                else -> R.string.index_working
            },
        )
        pause.setText(if (s.paused) R.string.resume_indexing else R.string.pause_indexing)
        pause.visibility = if (finished && !s.paused) View.GONE else View.VISIBLE
        faces.value().text = if (!s.facesWanted) context.getString(R.string.off) else context.getString(R.string.faces_in, c.faces, c.withFaces)
        model.value().setText(if (ready) R.string.installed else R.string.not_installed)
    }

    /** Only the app's own cache folder; everything in it can be made again. */
    private fun measure(clear: Boolean = false) {
        val app = context.applicationContext
        Thread {
            if (clear) app.cacheDir.listFiles()?.forEach(File::deleteRecursively)
            val bytes = app.cacheDir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
            post { cache.value().text = Formatter.formatShortFileSize(context, bytes) }
        }.start()
    }

    override fun onRemoved() {
        if (Indexer.listener === tell) Indexer.listener = null
    }
}

class DeveloperPage(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.developer_mode)) {
    private val rows = context.column {}

    init {
        add(context.sectionTitle(context.getString(R.string.models)), top = 8, bottom = 4)
        body.addView(rows, body.lp(MATCH, WRAP))
        listModels()
        add(context.sectionTitle(context.getString(R.string.face_matching)), top = 20)
        add(fact(context.getString(R.string.join_from), "0.60"))
        add(fact(context.getString(R.string.ask_from), "0.45"))
        add(fact(context.getString(R.string.faces_indexed), Indexer.status().counts.faces.toString()))
        add(context.sectionTitle(context.getString(R.string.dock_style)), top = 20)
        body.addView(context.choiceChips(resources.getStringArray(R.array.dock_styles).toList(), if (shell.prefs.getBoolean(AppShell.PREF_DOCK_B, false)) 1 else 0) { shell.setDockStyleB(it == 1) })
        if (Build.VERSION.SDK_INT >= 33) {
            add(context.sectionTitle(context.getString(R.string.dock_look)), top = 20)
            body.addView(context.choiceChips(resources.getStringArray(R.array.dock_looks).toList(), if (shell.prefs.getBoolean(AppShell.PREF_DOCK_GLASS, true)) 1 else 0) { shell.setDockGlass(it == 1) })
        }
    }

    private fun job(m: FaceModel) = context.getString(if (m == FaceModel.FINDER) R.string.finds_faces else R.string.matches_faces)
    private fun size(m: FaceModel) = "%.1f MB".format(m.bytes / 1e6)

    /** One line per model: tap for everything about it, the button does the obvious next step. */
    private fun listModels() {
        rows.removeAllViews()
        FaceModel.entries.forEach { m ->
            val there = m.installed(context)
            val button = if (there) context.icon(R.drawable.ic_check)
            else context.iconButton(R.drawable.ic_download, context.getString(R.string.download_item, m.title)) { download(m) }
            val line = context.getString(R.string.model_line, job(m), size(m), context.getString(if (there) R.string.installed else R.string.not_installed))
            rows.addView(settingRow(0, m.title, line, button) { details(m) }, rows.lp(MATCH, WRAP))
        }
    }

    private fun download(m: FaceModel) {
        shell.toast(R.string.downloading)
        shell.downloadModels(listOf(m)) { listModels() }
    }

    /** A model is recognised by its checksum, so either file can be picked from either row. */
    private fun load() = shell.actions.pickFile { uri ->
        val app = context.applicationContext
        Thread {
            val taken = FaceModel.take(app) { app.contentResolver.openInputStream(uri) }
            post {
                if (taken == null) shell.toast(R.string.not_a_model) else {
                    shell.toast(context.getString(R.string.model_loaded, taken.title))
                    listModels()
                    Indexer.poke()
                }
            }
        }.start()
    }

    private fun details(m: FaceModel) = shell.push(Sheet(shell, m.title) { sheet ->
        fun line(name: String, value: String) = addView(fact(name, value), lp(MATCH, WRAP, start = 20, end = 20))
        val there = m.installed(context)
        line(context.getString(R.string.status), context.getString(if (there) R.string.installed else R.string.not_installed))
        line(context.getString(R.string.size), size(m))
        addView(context.secondary("SHA-256  ${m.checksum}"), lp(MATCH, WRAP, start = 20, end = 20, top = 8))
        addView(context.row {
            gravity = android.view.Gravity.TOP
            if (!there) addView(context.iconAction(R.drawable.ic_download, context.getString(R.string.download)) { shell.pop(); download(m) }, lp(0, WRAP, 1f))
            addView(context.iconAction(R.drawable.ic_open, context.getString(R.string.load_file)) { shell.pop(); load() }, lp(0, WRAP, 1f))
            if (there) addView(context.iconAction(R.drawable.ic_delete, context.getString(R.string.delete), context.getColor(R.color.delete)) {
                m.delete(context)
                shell.pop()
                listModels()
                Indexer.poke()
            }, lp(0, WRAP, 1f))
        }, lp(MATCH, WRAP, start = 8, end = 8, top = 8))
        addView(context.secondary(context.getString(R.string.new_model_note)), lp(MATCH, WRAP, start = 20, end = 20, top = 4))
    })
}

class AboutPage(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.about)) {
    init {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        add(context.label(context.getString(R.string.app_name), 22, bold = true), top = 8)
        add(context.secondary(context.getString(R.string.version, info.versionName), 15), top = 2)
        val found = context.column { setPadding(dp(16), 0, dp(16), 0) }
        lateinit var check: TextView
        check = context.button(context.getString(R.string.check_for_updates), primary = false) {
            check.isEnabled = false
            check.setText(R.string.checking)
            found.removeAllViews()
            Thread {
                val latest = UpdateCheck.latest()
                post {
                    check.isEnabled = true
                    check.setText(R.string.check_for_updates)
                    val newer = latest != null && UpdateCheck.newer(latest.version, info.versionName ?: "")
                    found.addView(context.label(when {
                        latest == null -> context.getString(R.string.update_failed)
                        newer -> context.getString(R.string.update_available, latest.version)
                        else -> context.getString(R.string.up_to_date)
                    }, 15).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }, found.lp(MATCH, WRAP, top = 8))
                    // The browser downloads it; installing over the app keeps everything.
                    if (newer) found.addView(context.button(context.getString(R.string.download)) { browse(latest!!.download) }, found.lp(MATCH, WRAP, top = 8))
                }
            }.start()
        }
        add(check, top = 16)
        body.addView(found, body.lp(MATCH, WRAP))
        add(context.label(context.getString(R.string.works_offline), 15), top = 16)
        body.addView(settingRow(0, "Mohd Sabahat", GITHUB, context.icon(R.drawable.ic_open, context.getColor(R.color.text_secondary))) {
            browse("https://$GITHUB")
        }, body.lp(MATCH, WRAP, top = 12))
        add(context.sectionTitle(context.getString(R.string.made_with)), top = 20)
        LICENCES.forEach { (name, use, licence, address) ->
            body.addView(settingRow(0, name, context.getString(R.string.used_for, context.getString(use), licence), context.icon(R.drawable.ic_open, context.getColor(R.color.text_secondary))) {
                browse("https://$address")
            }, body.lp(MATCH, WRAP))
        }
    }

    private fun browse(address: String) {
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address))) }
        catch (_: ActivityNotFoundException) { shell.toast(R.string.no_app) }
    }

    private data class Licence(val name: String, val use: Int, val licence: String, val address: String)

    private companion object {
        const val GITHUB = "github.com/mohdsabahat"

        /** Everything in the app or downloaded by it that somebody else made. */
        val LICENCES = listOf(
            Licence("EdgeFace-XS (Idiap)", R.string.matches_faces, "CC BY-NC-SA 4.0", "huggingface.co/Idiap/EdgeFace-XS-GAMMA"),
            Licence("YuNet (Shiqi Yu)", R.string.finds_faces, "MIT", "github.com/opencv/opencv_zoo/blob/main/models/face_detection_yunet/LICENSE"),
            Licence("GeoNames", R.string.place_names, "CC BY 4.0", "www.geonames.org"),
            Licence("LiteRT (Google)", R.string.runs_models, "Apache 2.0", "github.com/google-ai-edge/LiteRT/blob/main/LICENSE"),
            Licence("AndroidX", R.string.app_parts, "Apache 2.0", "github.com/androidx/androidx/blob/androidx-main/LICENSE.txt"),
            Licence("Kotlin (JetBrains)", R.string.app_parts, "Apache 2.0", "github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt"),
        )
    }
}
