package com.github.ljarka.picfort.ui.school

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

private const val SELECTED_CHILD = "selected_child"

/** In SharedPreferences. The file and the key are older than the shared code: renaming them forgets the choice. */
class SavedSelectedChild @Inject constructor(@ApplicationContext context: Context) : SelectedChild {
    private val prefs = context.getSharedPreferences("school", Context.MODE_PRIVATE)

    override fun save(id: Long) = prefs.edit { putLong(SELECTED_CHILD, id) }

    override fun load(): Long? = prefs.getLong(SELECTED_CHILD, -1L).takeIf { it >= 0 }
}
