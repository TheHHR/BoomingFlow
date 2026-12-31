package com.mardous.booming.ui.component.preferences.dialog

import com.mardous.booming.extensions.withArgs
import android.app.Dialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.fragment.app.DialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.mardous.booming.R
import com.mardous.booming.extensions.create
import com.mardous.booming.extensions.resources.applyPlayerAccent
import com.mardous.booming.util.Preferences

/**
 * Manage the entries hidden with "Not artist" or "Not an album": uncheck
 * a row to restore it, or add a name manually.
 */
class IgnoredNamesPreferenceDialog : DialogFragment() {

    private val isAlbums by lazy { arguments?.getBoolean(ALBUMS) == true }

    private val active = mutableSetOf<String>()
    private val rows = LinkedHashMap<String, MaterialCheckBox>()
    private lateinit var container: LinearLayout

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        active.addAll(if (isAlbums) Preferences.ignoredAlbums else Preferences.ignoredArtists)

        container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Seed a row per ignored entry so the list can be reviewed and
        // items restored (unchecking a row removes it from the list).
        for (name in active) {
            container.addView(row(context, name))
        }

        val input = TextInputEditText(context).apply {
            hint = getString(if (isAlbums) R.string.ignored_albums_hint else R.string.ignored_artists_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        }
        val addButton = MaterialButton(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = getString(R.string.artist_separators_add)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                val value = input.text?.toString()?.trim().orEmpty()
                if (value.isNotEmpty() && !rows.containsKey(value.lowercase())) {
                    active.add(value)
                    container.addView(row(context, value))
                }
                input.setText("")
            }
        }
        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(input)
            addView(addButton)
        }

        val density = resources.displayMetrics.density
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (density * 20).toInt(), (density * 8).toInt(),
                (density * 20).toInt(), 0
            )
            addView(inputRow)
            addView(
                ScrollView(context).apply { addView(container) },
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (density * 320).toInt()
                )
            )
        }

        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (isAlbums) R.string.ignored_albums_title else R.string.ignored_artists_title)
            .setView(root)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (isAlbums) Preferences.ignoredAlbums = active.toList()
                else Preferences.ignoredArtists = active.toList()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create { it.applyPlayerAccent() }
    }

    private fun row(context: android.content.Context, name: String): MaterialCheckBox {
        val key = name.lowercase()
        val row = MaterialCheckBox(context).apply {
            text = name
            isChecked = true
            setOnCheckedChangeListener { _, checked ->
                if (checked) active.add(name) else {
                    active.removeAll { it.equals(name, ignoreCase = true) }
                }
                rows.remove(key)
                removeViewSelf()
            }
        }
        rows[key] = row
        return row
    }

    private fun MaterialCheckBox.removeViewSelf() {
        (parent as? ViewGroup)?.removeView(this)
    }

    companion object {
        private const val ALBUMS = "albums"

        fun forAlbums() = IgnoredNamesPreferenceDialog().withArgs { putBoolean(ALBUMS, true) }
    }
}
