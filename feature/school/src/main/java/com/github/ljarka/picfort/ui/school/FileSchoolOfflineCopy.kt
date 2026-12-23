package com.github.ljarka.picfort.ui.school

import android.content.Context
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class SavedSchool(val savedAt: Long, val server: String, val user: String, val raw: String)

/** A JSON file. Ignored (and deleted) after a logout or a change of server: it names both. */
@Singleton
class FileSchoolOfflineCopy @Inject constructor(
    @ApplicationContext context: Context,
    private val settings: FrameSettingsStore,
    private val tokens: AccessTokenStore,
    private val json: Json,
) : SchoolOfflineCopy {
    private val file = File(context.filesDir, "school.json")

    override fun save(raw: String) {
        val saved = SavedSchool(System.currentTimeMillis(), settings.frameUrl, tokens.userId, raw)
        runCatching { file.writeText(json.encodeToString(SavedSchool.serializer(), saved)) }
    }

    override fun load(): Pair<Long, String>? {
        val saved =
            runCatching { json.decodeFromString(SavedSchool.serializer(), file.readText()) }.getOrNull() ?: return null
        if (saved.server != settings.frameUrl || saved.user != tokens.userId) {
            file.delete()
            return null
        }
        return saved.savedAt to saved.raw
    }
}
