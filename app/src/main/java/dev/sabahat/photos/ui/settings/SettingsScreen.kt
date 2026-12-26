package dev.sabahat.photos.ui.settings

import android.view.View
import android.widget.Switch
import dev.sabahat.photos.R
import dev.sabahat.photos.ui.*
import dev.sabahat.photos.ui.people.PeopleScreen

private val THEMES = listOf("System", "Light", "Dark")

/** Appearance and the grouping switch work; the sub pages are design only, except the dock style in Developer mode. */
class SettingsScreen(shell: AppShell) : PageScreen(shell, "Settings") {
    init {
        add(context.sectionTitle("Appearance"), top = 8)
        body.addView(context.choiceChips(THEMES, shell.prefs.getInt(AppShell.PREF_THEME, 0)) {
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
        row(settingRow(R.drawable.ic_people, "Face grouping", "Stays on this phone", grouping) {
            grouping.toggle()
            shell.prefs.edit().putBoolean(PeopleScreen.PREF_GROUPING, grouping.isChecked).apply()
            shell.refreshPeople()
        }, top = 16)
        row(settingRow(R.drawable.ic_backup, "Backup", "Never backed up") { shell.push(BackupPage(shell)) })
        row(settingRow(R.drawable.ic_storage, "Storage", "Caches, models and exact copies") { shell.push(StoragePage(shell)) })
        row(settingRow(R.drawable.ic_code, "Developer mode", "Models, matching and dock style") { shell.push(DeveloperPage(shell)) })
        row(settingRow(R.drawable.ic_info, "About", "Version and licences") { shell.push(AboutPage(shell)) })
    }
}

/** Label on the left, value on the right. */
internal fun PageScreen.fact(name: String, value: String) = context.row {
    minimumHeight = dp(44)
    addView(context.label(name, 15), lp(0, WRAP, 1f))
    addView(context.label(value, 15, context.getColor(R.color.text_secondary)), lp(WRAP, WRAP, start = 12))
}

class BackupPage(shell: AppShell) : PageScreen(shell, "Backup") {
    init {
        add(context.label("One encrypted file, saved where you choose: this phone or Drive.", 15), top = 8)
        add(context.button("Back up now") { shell.notBuilt() }, top = 20)
        add(context.button("Restore from a file", primary = false) { shell.notBuilt() }, top = 10)
        add(context.sectionTitle("What is in it"), top = 28)
        listOf("People, names and relations", "Face data and your yes/no answers", "Favourites and renamed places", "Settings and pinned apps").forEach {
            add(context.row { addView(context.icon(R.drawable.ic_check), lp(24, 24, end = 12)); addView(context.label(it, 15), lp(0, WRAP, 1f)) }, top = 12)
        }
        add(context.secondary("Your photos are not included."), top = 16)
    }
}

class StoragePage(shell: AppShell) : PageScreen(shell, "Storage", "Not measured yet") {
    init {
        add(fact("Photo index", "–"), top = 8)
        add(fact("Faces", "–"))
        add(fact("Face model", "–"))
        add(fact("Thumbnail cache", "–"))
        add(context.button("Clear cache", primary = false) { shell.notBuilt() }, top = 12)
        body.addView(settingRow(R.drawable.ic_copies, "Exact copies", "Find identical files and keep one") { shell.notBuilt() }, body.lp(MATCH, WRAP, top = 16))
    }
}

private class Model(val name: String, val job: String, val size: String)

class DeveloperPage(shell: AppShell) : PageScreen(shell, "Developer mode") {
    private val models = listOf(
        Model("BlazeFace", "Finds faces", "0.2 MB"),
        Model("EdgeFace-XS", "Matches faces", "2.3 MB"),
    )

    init {
        add(context.sectionTitle("Models"), top = 8, bottom = 4)
        models.forEach { m ->
            // One line per model: tap for everything about it, the button does the obvious next step.
            val download = context.iconButton(R.drawable.ic_download, "Download ${m.name}") { shell.notBuilt() }
            body.addView(settingRow(0, m.name, "${m.job} · ${m.size} · not downloaded", download) { details(m) }, body.lp(MATCH, WRAP))
        }
        add(context.sectionTitle("Face matching"), top = 20)
        add(fact("Join without asking from", "0.60"))
        add(fact("Ask yes or no from", "0.45"))
        add(fact("Faces indexed", "–"))
        add(context.sectionTitle("Dock style"), top = 20)
        body.addView(context.choiceChips(listOf("A  Solid capsule", "B  Filled icon"), if (shell.prefs.getBoolean(AppShell.PREF_DOCK_B, false)) 1 else 0) { shell.setDockStyleB(it == 1) })
    }

    private fun details(m: Model) = shell.push(Sheet(shell, m.name) { _ ->
        fun line(name: String, value: String) = addView(fact(name, value), lp(MATCH, WRAP, start = 20, end = 20))
        line("Status", "Not downloaded")
        line("Size", m.size)
        line("Address", "Not set")
        line("SHA-256", "Not set")
        line("Load time", "–")
        line("Time per face", "–")
        addView(context.row {
            gravity = android.view.Gravity.TOP
            addView(context.iconAction(R.drawable.ic_download, "Download") { shell.notBuilt() }, lp(0, WRAP, 1f))
            addView(context.iconAction(R.drawable.ic_open, "Load file") { shell.notBuilt() }, lp(0, WRAP, 1f))
            addView(context.iconAction(R.drawable.ic_delete, "Delete", context.getColor(R.color.delete)) { shell.notBuilt() }, lp(0, WRAP, 1f))
        }, lp(MATCH, WRAP, start = 8, end = 8, top = 8))
        addView(context.secondary("A new matching model means scanning every face again."), lp(MATCH, WRAP, start = 20, end = 20, top = 4))
    })
}

class AboutPage(shell: AppShell) : PageScreen(shell, "About") {
    init {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        add(context.label(context.getString(R.string.app_name), 22, bold = true), top = 8)
        add(context.secondary("Version ${info.versionName}", 15), top = 2)
        add(context.label("Works offline. Photos, faces and places never leave this phone.", 15), top = 16)
        add(context.sectionTitle("Made with"), top = 28)
        listOf("LiteRT" to "Apache 2.0", "BlazeFace" to "Apache 2.0", "EdgeFace-XS" to "Non-commercial", "GeoNames" to "CC BY 4.0").forEach { (n, l) -> add(fact(n, l)) }
    }
}
