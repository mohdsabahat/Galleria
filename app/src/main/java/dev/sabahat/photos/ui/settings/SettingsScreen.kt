package dev.sabahat.photos.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.Switch
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.people.PeopleScreen

/** Appearance and the grouping switch work; so do the trash and the dock choices in Developer mode; the rest is design only. */
class SettingsScreen(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.settings)) {
    init {
        add(context.sectionTitle(context.getString(R.string.appearance)), top = 8)
        body.addView(context.choiceChips(resources.getStringArray(R.array.themes).toList(), shell.prefs.getInt(AppShell.PREF_THEME, 0)) {
            shell.prefs.edit().putInt(AppShell.PREF_THEME, it).commit()
            shell.restart()
        })
        val grouping = Switch(context).apply {
            isChecked = shell.prefs.getBoolean(PeopleScreen.PREF_GROUPING, true)
            isClickable = false
            background = null
            val tint = context.getColor(R.color.text)
            thumbTintList = android.content.res.ColorStateList.valueOf(tint)
            trackTintList = android.content.res.ColorStateList.valueOf(tint)
        }
        fun row(v: View, top: Int = 0) = body.addView(v, body.lp(MATCH, WRAP, top = top))
        row(settingRow(R.drawable.ic_people, context.getString(R.string.face_grouping), context.getString(R.string.stays_on_phone), grouping) {
            grouping.toggle()
            shell.prefs.edit().putBoolean(PeopleScreen.PREF_GROUPING, grouping.isChecked).apply()
            shell.refreshPeople()
        }, top = 16)
        row(settingRow(R.drawable.ic_backup, context.getString(R.string.backup), context.getString(R.string.never_backed_up)) { shell.push(BackupPage(shell)) })
        if (Build.VERSION.SDK_INT >= 30) row(settingRow(R.drawable.ic_delete, context.getString(R.string.trash), context.getString(R.string.trash_row)) { shell.push(TrashScreen(shell)) })
        row(settingRow(R.drawable.ic_storage, context.getString(R.string.storage), context.getString(R.string.storage_about)) { shell.push(StoragePage(shell)) })
        row(settingRow(R.drawable.ic_code, context.getString(R.string.developer_mode), context.getString(R.string.developer_about)) { shell.push(DeveloperPage(shell)) })
        row(settingRow(R.drawable.ic_info, context.getString(R.string.about), context.getString(R.string.about_about)) { shell.push(AboutPage(shell)) })
    }
}

/** Label on the left, value on the right. */
internal fun PageScreen.fact(name: String, value: String) = context.row {
    minimumHeight = dp(44)
    addView(context.label(name, 15), lp(0, WRAP, 1f))
    addView(context.label(value, 15, context.getColor(R.color.text_secondary)), lp(WRAP, WRAP, start = 12))
}

class BackupPage(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.backup)) {
    init {
        add(context.label(context.getString(R.string.backup_about), 15), top = 8)
        add(context.button(context.getString(R.string.back_up_now)) { shell.notBuilt() }, top = 20)
        add(context.button(context.getString(R.string.restore), primary = false) { shell.notBuilt() }, top = 10)
        add(context.sectionTitle(context.getString(R.string.backup_what)), top = 28)
        resources.getStringArray(R.array.backup_contents).forEach {
            add(context.row { addView(context.icon(R.drawable.ic_check), lp(24, 24, end = 12)); addView(context.label(it, 15), lp(0, WRAP, 1f)) }, top = 12)
        }
        add(context.secondary(context.getString(R.string.backup_no_photos)), top = 16)
    }
}

class StoragePage(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.storage), shell.context.getString(R.string.not_measured)) {
    init {
        add(fact(context.getString(R.string.photo_index), "–"), top = 8)
        add(fact(context.getString(R.string.faces), "–"))
        add(fact(context.getString(R.string.face_model), "–"))
        add(fact(context.getString(R.string.thumbnail_cache), "–"))
        add(context.button(context.getString(R.string.clear_cache), primary = false) { shell.notBuilt() }, top = 12)
        body.addView(settingRow(R.drawable.ic_copies, context.getString(R.string.exact_copies), context.getString(R.string.exact_copies_about)) { shell.notBuilt() }, body.lp(MATCH, WRAP, top = 16))
    }
}

private class Model(val name: String, val job: Int, val size: String)

class DeveloperPage(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.developer_mode)) {
    private val models = listOf(
        Model("BlazeFace", R.string.finds_faces, "0.2 MB"),
        Model("EdgeFace-XS", R.string.matches_faces, "2.3 MB"),
    )

    init {
        add(context.sectionTitle(context.getString(R.string.models)), top = 8, bottom = 4)
        models.forEach { m ->
            // One line per model: tap for everything about it, the button does the obvious next step.
            val download = context.iconButton(R.drawable.ic_download, context.getString(R.string.download_item, m.name)) { shell.notBuilt() }
            body.addView(settingRow(0, m.name, context.getString(R.string.model_line, context.getString(m.job), m.size), download) { details(m) }, body.lp(MATCH, WRAP))
        }
        add(context.sectionTitle(context.getString(R.string.face_matching)), top = 20)
        add(fact(context.getString(R.string.join_from), "0.60"))
        add(fact(context.getString(R.string.ask_from), "0.45"))
        add(fact(context.getString(R.string.faces_indexed), "–"))
        add(context.sectionTitle(context.getString(R.string.dock_style)), top = 20)
        body.addView(context.choiceChips(resources.getStringArray(R.array.dock_styles).toList(), if (shell.prefs.getBoolean(AppShell.PREF_DOCK_B, false)) 1 else 0) { shell.setDockStyleB(it == 1) })
        if (Build.VERSION.SDK_INT >= 33) {
            add(context.sectionTitle(context.getString(R.string.dock_look)), top = 20)
            body.addView(context.choiceChips(resources.getStringArray(R.array.dock_looks).toList(), if (shell.prefs.getBoolean(AppShell.PREF_DOCK_GLASS, false)) 1 else 0) { shell.setDockGlass(it == 1) })
        }
    }

    private fun details(m: Model) = shell.push(Sheet(shell, m.name) { _ ->
        fun line(name: String, value: String) = addView(fact(name, value), lp(MATCH, WRAP, start = 20, end = 20))
        line(context.getString(R.string.status), context.getString(R.string.not_downloaded))
        line(context.getString(R.string.size), m.size)
        line(context.getString(R.string.address), context.getString(R.string.not_set))
        line("SHA-256", context.getString(R.string.not_set))
        line(context.getString(R.string.load_time), "–")
        line(context.getString(R.string.time_per_face), "–")
        addView(context.row {
            gravity = android.view.Gravity.TOP
            addView(context.iconAction(R.drawable.ic_download, context.getString(R.string.download)) { shell.notBuilt() }, lp(0, WRAP, 1f))
            addView(context.iconAction(R.drawable.ic_open, context.getString(R.string.load_file)) { shell.notBuilt() }, lp(0, WRAP, 1f))
            addView(context.iconAction(R.drawable.ic_delete, context.getString(R.string.delete), context.getColor(R.color.delete)) { shell.notBuilt() }, lp(0, WRAP, 1f))
        }, lp(MATCH, WRAP, start = 8, end = 8, top = 8))
        addView(context.secondary(context.getString(R.string.new_model_note)), lp(MATCH, WRAP, start = 20, end = 20, top = 4))
    })
}

class AboutPage(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.about)) {
    init {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        add(context.label(context.getString(R.string.app_name), 22, bold = true), top = 8)
        add(context.secondary(context.getString(R.string.version, info.versionName), 15), top = 2)
        add(context.label(context.getString(R.string.works_offline), 15), top = 16)
        body.addView(settingRow(0, "Mohd Sabahat", GITHUB, context.icon(R.drawable.ic_open, context.getColor(R.color.text_secondary))) {
            // The browser goes online, not this app.
            try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://$GITHUB"))) }
            catch (_: ActivityNotFoundException) { shell.toast(R.string.no_app) }
        }, body.lp(MATCH, WRAP, top = 12))
        add(context.sectionTitle(context.getString(R.string.made_with)), top = 20)
        listOf("LiteRT" to "Apache 2.0", "BlazeFace" to "Apache 2.0", "EdgeFace-XS" to context.getString(R.string.non_commercial), "GeoNames" to "CC BY 4.0").forEach { (n, l) -> add(fact(n, l)) }
    }

    private companion object { const val GITHUB = "github.com/mohdsabahat" }
}
