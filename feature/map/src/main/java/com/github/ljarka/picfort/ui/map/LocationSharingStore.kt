package com.github.ljarka.picfort.ui.map

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** "Share my location" on this phone, per Immich user: someone else signing in decides for themselves. */
internal interface LocationSharingStore {
    /** On by default (owner decision, ADR 0027). Nothing is sent before Android's permission. */
    fun isSharing(userId: String): Boolean

    fun setSharing(userId: String, value: Boolean)

    /** Sharing was turned off, but the server still has to delete the position. */
    fun isDeletePending(userId: String): Boolean

    fun setDeletePending(userId: String, value: Boolean)
}

internal class PreferencesLocationSharingStore @Inject constructor(@ApplicationContext context: Context) :
    LocationSharingStore {
    private val prefs = context.getSharedPreferences("location_sharing", Context.MODE_PRIVATE)

    override fun isSharing(userId: String) = prefs.getBoolean("sharing:$userId", true)

    override fun setSharing(userId: String, value: Boolean) = prefs.edit { putBoolean("sharing:$userId", value) }

    override fun isDeletePending(userId: String) = prefs.getBoolean("delete:$userId", false)

    override fun setDeletePending(userId: String, value: Boolean) = prefs.edit { putBoolean("delete:$userId", value) }
}
