package com.github.ljarka.picfort.ui.map

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** What the family map shows on this phone. */
internal interface MapPreferences {
    /** The "Notes" switch (T-154), on by default. */
    var showNotes: Boolean

    /** The "Photos" switch (T-153), off by default. */
    var showPhotos: Boolean
}

internal class PhoneMapPreferences @Inject constructor(@ApplicationContext context: Context) : MapPreferences {
    private val prefs = context.getSharedPreferences("family_map", Context.MODE_PRIVATE)

    override var showNotes: Boolean
        get() = prefs.getBoolean("notes", true)
        set(value) = prefs.edit { putBoolean("notes", value) }

    override var showPhotos: Boolean
        get() = prefs.getBoolean("photos", false)
        set(value) = prefs.edit { putBoolean("photos", value) }
}
