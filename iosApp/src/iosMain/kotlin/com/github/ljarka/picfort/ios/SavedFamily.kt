package com.github.ljarka.picfort.ios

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
private data class SavedFamilyFile(val server: String, val user: String, val family: FamilyAnswers)

/**
 * The last known family in a JSON file, for a start without a connection. Ignored (and deleted) when someone
 * else signs in or the server changes, and left out of backups, like the timetable of `:shared:school`.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class SavedFamily(
    private val server: String,
    private val user: String,
    private val file: NSURL? = familyFile(),
) {

    fun save(family: FamilyAnswers) {
        val target = file ?: return
        val text = Json.encodeToString(SavedFamilyFile.serializer(), SavedFamilyFile(server, user, family))
        val written = NSString.create(string = text)
            .writeToURL(target, atomically = true, encoding = NSUTF8StringEncoding, error = null)
        if (written) target.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    }

    fun load(): FamilyAnswers? {
        val text = file?.let { NSString.stringWithContentsOfURL(it, NSUTF8StringEncoding, null) } ?: return null
        val saved = runCatching { Json.decodeFromString(SavedFamilyFile.serializer(), text) }.getOrNull()
        if (saved == null || saved.server != server || saved.user != user) {
            delete()
            return null
        }
        return saved.family
    }

    fun delete() {
        file?.let { NSFileManager.defaultManager.removeItemAtURL(it, error = null) }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun familyFile(): NSURL? = NSFileManager.defaultManager.URLForDirectory(
    NSApplicationSupportDirectory,
    inDomain = NSUserDomainMask,
    appropriateForURL = null,
    create = true,
    error = null,
)?.URLByAppendingPathComponent("family.json")
