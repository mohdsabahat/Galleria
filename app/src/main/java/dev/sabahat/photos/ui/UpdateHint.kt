package dev.sabahat.photos.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import dev.sabahat.photos.R
import dev.sabahat.photos.data.UpdateCheck

/**
 * Suggests an update when this version is far behind. Looks once a week at most, and only after the owner said yes:
 * asked a day after installing, and after a no again [ASK_AGAIN_DAYS] days later. The switch in Settings ends the asking.
 */
class UpdateHint(private val shell: AppShell) {
    private val context = shell.context
    private val prefs = shell.prefs
    private val info = context.packageManager.getPackageInfo(context.packageName, 0)
    private val now = System.currentTimeMillis()

    /** Soon after the app opened. [free]: nothing is open that a sheet would interrupt. */
    fun run(free: () -> Boolean) {
        if (!prefs.contains(PREF)) {
            if (now - info.firstInstallTime > DAY && now >= prefs.getLong(ASK_NEXT, 0) && free()) ask()
            return
        }
        if (!prefs.getBoolean(PREF, false) || now < prefs.getLong(NEXT, 0)) return
        Thread {
            val latest = UpdateCheck.latest()
            shell.post {
                wait(if (latest == null) 1 else 7)
                if (latest == null || !UpdateCheck.farBehind(info.versionName ?: "", latest.version)) return@post
                if (free()) suggest(latest) else wait(0)
            }
        }.start()
    }

    private fun wait(days: Int) = prefs.edit().putLong(NEXT, now + days * DAY).apply()

    private fun ask() {
        prefs.edit().putLong(ASK_NEXT, now + ASK_AGAIN_DAYS * DAY).apply() // closing the sheet is a no for now
        shell.push(Sheet(shell, context.getString(R.string.suggest_updates_question)) { sheet ->
            addView(context.secondary(context.getString(R.string.suggest_updates_about), 15), lp(MATCH, WRAP, start = 20, end = 20))
            addView(context.row {
                addView(context.button(context.getString(R.string.no_thanks), primary = false) { shell.close(sheet) }, lp(0, WRAP, 1f, end = 6))
                addView(context.button(context.getString(R.string.yes)) { prefs.edit().putBoolean(PREF, true).apply(); shell.close(sheet) }, lp(0, WRAP, 1f, start = 6))
            }, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
        })
    }

    private fun suggest(latest: UpdateCheck.Release) {
        wait(14)
        shell.push(Sheet(shell, context.getString(R.string.update_available, latest.version).trimEnd('.')) { sheet ->
            addView(context.secondary(context.getString(R.string.update_about, info.versionName), 15), lp(MATCH, WRAP, start = 20, end = 20))
            addView(context.row {
                addView(context.button(context.getString(R.string.later), primary = false) { shell.close(sheet) }, lp(0, WRAP, 1f, end = 6))
                addView(context.button(context.getString(R.string.download)) {
                    shell.close(sheet)
                    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(latest.download))) }
                    catch (_: ActivityNotFoundException) { shell.toast(R.string.no_app) }
                }, lp(0, WRAP, 1f, start = 6))
            }, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
        })
    }

    companion object {
        const val PREF = "suggest_updates"
        private const val ASK_NEXT = "suggest_updates_ask"
        private const val ASK_AGAIN_DAYS = 14
        private const val NEXT = "update_next"
        private const val DAY = 24 * 3600_000L
    }
}
