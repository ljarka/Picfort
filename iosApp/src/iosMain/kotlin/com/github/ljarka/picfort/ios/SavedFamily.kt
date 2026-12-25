package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.model.ImmichUser
import com.github.ljarka.picfort.ui.family.FamilyOfflineCopy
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

/** What both servers last said about the family. */
@Serializable
private data class SavedFamilyFile(
    val server: String,
    val user: String,
    /** Null until Immich has answered once. */
    val users: List<SavedUser>? = null,
    /** The answer to `GET /family` as it came. */
    val profiles: String? = null,
    /** Member id → who they are in my Immich photos. */
    val faces: Map<String, String> = emptyMap(),
)

@Serializable
private data class SavedUser(
    val id: String,
    val name: String,
    val avatarColor: String? = null,
    val hasProfileImage: Boolean = false,
    val profileChangedAt: Long? = null,
)

/**
 * The last known family in a JSON file, for a start without a connection. Ignored (and deleted) when someone
 * else signs in or the server changes, and left out of backups, like the timetable of `:shared:school`.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class SavedFamily(
    private val server: String,
    private val user: String,
    private val file: NSURL? = familyFile(),
) : FamilyOfflineCopy {
    private var saved = read() ?: SavedFamilyFile(server, user)

    val users: List<ImmichUser>?
        get() = saved.users?.map { ImmichUser(it.id, it.name, it.avatarColor, it.hasProfileImage, it.profileChangedAt) }

    fun saveUsers(users: List<ImmichUser>) = write(
        saved.copy(
            users = users.map { SavedUser(it.id, it.name, it.avatarColor, it.hasProfileImage, it.profileChangedAt) },
        ),
    )

    override fun save(raw: String) = write(saved.copy(profiles = raw))

    override fun load(): String? = saved.profiles

    /** Only the profiles: the server doesn't have them any more. */
    override fun clear() = write(saved.copy(profiles = null))

    override fun saveMyPeople(people: Map<String, String>) = write(saved.copy(faces = people))

    override fun loadMyPeople(): Map<String, String> = saved.faces

    /** Every minute brings the same family again: only a change is written. */
    private fun write(family: SavedFamilyFile) {
        if (family == saved) return
        saved = family
        val target = file ?: return
        val written = NSString.create(string = Json.encodeToString(SavedFamilyFile.serializer(), family))
            .writeToURL(target, atomically = true, encoding = NSUTF8StringEncoding, error = null)
        if (written) target.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    }

    private fun read(): SavedFamilyFile? {
        val text = file?.let { NSString.stringWithContentsOfURL(it, NSUTF8StringEncoding, null) } ?: return null
        val found = runCatching { Json.decodeFromString(SavedFamilyFile.serializer(), text) }.getOrNull()
        if (found == null || found.server != server || found.user != user) {
            delete()
            return null
        }
        return found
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
