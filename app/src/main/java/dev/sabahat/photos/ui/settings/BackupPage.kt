package dev.sabahat.photos.ui.settings

import android.net.Uri
import android.provider.DocumentsContract
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Backup
import dev.sabahat.photos.data.Backup.Problem
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.ml.FaceModel
import dev.sabahat.photos.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** "27 Dec 2026", or that there is no backup yet. */
fun lastBackup(shell: AppShell): String {
    val at = shell.prefs.getLong(PREF_LAST, 0)
    return if (at == 0L) shell.context.getString(R.string.never_backed_up) else shell.context.getString(R.string.last_backup, day(at))
}

private const val PREF_LAST = "last_backup"
private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

/** One encrypted file to keep somewhere safe, and back again. */
class BackupPage(shell: AppShell) : PageScreen(shell, shell.context.getString(R.string.backup), lastBackup(shell)) {
    private val make = context.button(context.getString(R.string.back_up_now)) { choosePassword() }
    private val restore = context.button(context.getString(R.string.restore), primary = false) { shell.actions.pickFile(::askPassword) }
    private val state = context.secondary("", 15).apply { accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE }

    init {
        add(context.label(context.getString(R.string.backup_about), 15), top = 8)
        add(make, top = 20)
        add(restore, top = 10)
        add(state, top = 12)
        add(context.sectionTitle(context.getString(R.string.backup_what)), top = 16)
        resources.getStringArray(R.array.backup_contents).forEach {
            add(context.row { addView(context.icon(R.drawable.ic_check), lp(24, 24, end = 12)); addView(context.label(it, 15), lp(0, WRAP, 1f)) }, top = 12)
        }
        add(context.secondary(context.getString(R.string.backup_no_photos)), top = 16)
    }

    /** [text] while something runs, null when done. */
    private fun busy(text: Int?) {
        make.isEnabled = text == null
        restore.isEnabled = text == null
        make.alpha = if (text == null) 1f else 0.4f
        restore.alpha = make.alpha
        state.text = text?.let(context::getString) ?: ""
    }

    private fun LinearLayout.password(hint: Int, top: Int) = EditText(context).apply {
        this.hint = context.getString(hint)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        background = context.rounded(context.getColor(R.color.surface), 12, context.getColor(R.color.dock_outline))
        setPadding(dp(16), dp(12), dp(16), dp(12))
        minHeight = dp(48)
    }.also { addView(it, lp(MATCH, WRAP, start = 20, end = 20, top = top)) }

    private fun LinearLayout.note(text: String) = addView(context.secondary(text, 15), lp(MATCH, WRAP, start = 20, end = 20))

    private fun choosePassword() = shell.push(Sheet(shell, context.getString(R.string.backup_password)) { sheet ->
        note(context.getString(R.string.backup_password_about))
        val first = password(R.string.password, 12)
        val second = password(R.string.password_again, 10)
        addView(context.button(context.getString(R.string.choose_place)) {
            val word = first.text.toString()
            when {
                word.length < SHORTEST -> shell.toast(context.getString(R.string.password_short, SHORTEST))
                word != second.text.toString() -> shell.toast(R.string.password_differs)
                else -> {
                    shell.close(sheet)
                    shell.actions.createFile("${context.getString(R.string.app_name)} ${LocalDate.now()}.backup") { save(it, word.toCharArray()) }
                }
            }
        }, lp(MATCH, WRAP, start = 20, end = 20, top = 16))
    })

    private fun save(to: Uri, password: CharArray) {
        busy(R.string.backing_up)
        val app = context.applicationContext
        Thread {
            val saved = try {
                val file = Backup.make(app, password)
                app.contentResolver.openOutputStream(to, "wt")!!.use { it.write(file) }
                // A backup counts only when what is in the file now can be opened.
                app.contentResolver.openInputStream(to)!!.use { Backup.open(it, password) }
            } catch (e: Throwable) {
                android.util.Log.e(TAG, "backup failed", e)
                try { DocumentsContract.deleteDocument(app.contentResolver, to) } catch (_: Exception) {}
                null
            }
            shell.post {
                busy(null)
                if (saved == null) { state.setText(R.string.backup_failed); return@post }
                shell.prefs.edit().putLong(PREF_LAST, saved.made).apply()
                header.setSubtitle(lastBackup(shell))
                state.text = context.getString(R.string.backup_done, saved.named, "%,d".format(saved.photos))
            }
        }.start()
    }

    private fun askPassword(from: Uri) = shell.push(Sheet(shell, context.getString(R.string.restore)) { sheet ->
        val field = password(R.string.password, 8)
        addView(context.button(context.getString(R.string.open_backup)) {
            val word = field.text.toString().toCharArray()
            shell.close(sheet)
            read(from, word)
        }, lp(MATCH, WRAP, start = 20, end = 20, top = 16))
    })

    private fun read(from: Uri, password: CharArray) = work(R.string.opening_backup, { app ->
        app.contentResolver.openInputStream(from)!!.use { Backup.open(it, password) }
    }) { content ->
        shell.push(Sheet(shell, context.getString(R.string.restore_question)) { sheet ->
            note(context.getString(R.string.restore_about, day(content.made), content.named, "%,d".format(content.photos), content.favourites))
            addView(context.button(context.getString(R.string.restore_now)) { shell.close(sheet); restore(content) }, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
        })
    }

    private fun restore(content: Backup.Content) = work(R.string.restoring, { app -> content.restore(app) }) { found ->
        Indexer.poke()
        shell.push(Sheet(shell, context.getString(R.string.restored)) { _ ->
            note(context.getString(R.string.restored_about, "%,d".format(found), "%,d".format(content.photos)))
            // On a new phone the names are back at once; new photos need the models.
            if (shell.prefs.getBoolean(Indexer.PREF_FACES, false) && !FaceModel.ready(context))
                addView(context.button(context.getString(R.string.download_models)) { shell.downloadModels { shell.restart() } }, lp(MATCH, WRAP, start = 20, end = 20, top = 20))
            addView(context.button(context.getString(R.string.done), primary = false) { shell.restart() }, lp(MATCH, WRAP, start = 20, end = 20, top = 12)) // theme and dock too
        })
    }

    /** Runs [task] off the main thread; [then] only when it worked. */
    private fun <T> work(text: Int, task: (android.content.Context) -> T, then: (T) -> Unit) {
        busy(text)
        val app = context.applicationContext
        Thread {
            val result = try { Result.success(task(app)) } catch (e: Throwable) { android.util.Log.e(TAG, "failed", e); Result.failure(e) }
            shell.post {
                busy(null)
                result.onSuccess(then).onFailure { e ->
                    state.setText(when ((e as? Backup.Failed)?.problem) {
                        Problem.PASSWORD -> R.string.wrong_password
                        Problem.NOT_A_BACKUP -> R.string.not_a_backup
                        Problem.NEWER -> R.string.newer_backup
                        Problem.OTHER_MODEL -> R.string.other_model_backup
                        else -> R.string.restore_failed
                    })
                }
            }
        }.start()
    }

    private companion object {
        const val TAG = "Backup"
        const val SHORTEST = 8
    }
}
