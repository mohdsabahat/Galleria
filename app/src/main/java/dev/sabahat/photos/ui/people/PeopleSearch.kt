package dev.sabahat.photos.ui.people

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import dev.sabahat.photos.R
import dev.sabahat.photos.data.Indexer
import dev.sabahat.photos.ui.*

/** Find somebody by name or relation. Without a word: everybody, named people first. */
class PeopleSearch(shell: AppShell, private val onChanged: () -> Unit) : PageScreen(shell, shell.context.getString(R.string.find_person)) {
    private val field = EditText(context).apply {
        hint = context.getString(R.string.name_or_relation)
        setHintTextColor(context.getColor(R.color.text_secondary))
        textSize = 16f
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        maxLines = 1
        minHeight = dp(48)
        background = context.rounded(context.getColor(R.color.surface), 24)
        setPadding(dp(18), 0, dp(18), 0)
    }
    private val list = context.column {}
    private var people = load()

    init {
        add(field, top = 4, bottom = 8)
        add(list, side = 0)
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = fill()
        })
        fill()
        field.post {
            field.requestFocus()
            context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
        }
    }

    private fun load() = Indexer.people.people().sortedBy { it.name.isEmpty() }

    private fun fill() {
        val word = field.text.toString().trim()
        fun starts(text: String) = text.startsWith(word, ignoreCase = true) || text.split(' ').any { it.startsWith(word, ignoreCase = true) }
        val found = if (word.isEmpty()) people else people.filter { p -> p.names.any(::starts) || p.relation?.let(::starts) == true }
        list.removeAllViews()
        if (found.isEmpty()) list.addView(context.secondary(context.getString(R.string.nobody_by_name), 15), list.lp(MATCH, WRAP, start = 20, end = 20, top = 12))
        found.forEach { p ->
            val count = resources.getQuantityString(R.plurals.photo_count, p.count, p.count)
            list.addView(context.personLine(p.cover, context.nameOf(p), listOfNotNull(p.relation, count).joinToString(" · ")) {
                shell.push(PersonScreen(shell, p) { onChanged(); people = load(); fill() })
            }, list.lp(MATCH, WRAP))
        }
    }
}
