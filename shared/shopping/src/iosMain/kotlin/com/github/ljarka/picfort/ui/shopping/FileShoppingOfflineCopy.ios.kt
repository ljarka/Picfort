package com.github.ljarka.picfort.ui.shopping

import kotlin.time.Clock
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfURL
import platform.Foundation.writeToURL

@Serializable
private data class SavedLists(val savedAt: Long, val server: String, val user: String, val raw: String)

/**
 * A JSON file, as on Android. Ignored (and deleted) when someone else signs in or the server changes: it names
 * both. Left out of iCloud and computer backups, as on Android.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class FileShoppingOfflineCopy(
    private val server: String,
    private val user: String,
    private val file: NSURL? = applicationSupport()?.URLByAppendingPathComponent("shopping_lists.json"),
) : OfflineCopy {

    override fun save(raw: String) {
        val saved = SavedLists(Clock.System.now().toEpochMilliseconds(), server, user, raw)
        val text = NSString.create(string = Json.encodeToString(SavedLists.serializer(), saved))
        val target = file ?: return
        if (text.writeToURL(target, atomically = true, encoding = NSUTF8StringEncoding, error = null)) {
            target.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        }
    }

    override fun load(): Pair<Long, String>? {
        val text = file?.let { NSString.stringWithContentsOfURL(it, NSUTF8StringEncoding, null) } ?: return null
        val saved = runCatching { Json.decodeFromString(SavedLists.serializer(), text) }.getOrNull() ?: return null
        if (saved.server != server || saved.user != user) {
            delete()
            return null
        }
        return saved.savedAt to saved.raw
    }

    fun delete() {
        file?.let { NSFileManager.defaultManager.removeItemAtURL(it, error = null) }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun applicationSupport(): NSURL? = NSFileManager.defaultManager.URLForDirectory(
    NSApplicationSupportDirectory,
    inDomain = NSUserDomainMask,
    appropriateForURL = null,
    create = true,
    error = null,
)
