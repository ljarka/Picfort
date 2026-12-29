package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.server.ServerAccess
import platform.Foundation.NSUserDefaults

private const val IMMICH = "immich"
private const val PICFORT = "picfort"
private const val LAST_IMMICH = "last_immich"
private const val LAST_PICFORT = "last_picfort"
private const val USER_ID = "user_id"
private const val EMAIL = "email"
private const val TOKEN = "immich_token"
private const val KEY = "picfort_key"

/** Who is signed in and where. Not a data class: `toString()` must not show the token and the key. */
internal class Connection(
    val immich: String,
    val picfort: String,
    val userId: String,
    val email: String,
    private val token: String,
    private val key: String,
) {
    /** For the Picfort server. */
    fun access() = ServerAccess(picfort, token, key)

    /** For Immich, which never gets the Picfort key. */
    fun immichAccess() = ServerAccess(immich, token)

    /** False when the Keychain refused: the login would be gone at the next start. */
    fun save(): Boolean = save(
        writeSecret = Keychain::write,
        deleteSecret = Keychain::delete,
        settings = NSUserDefaults.standardUserDefaults,
    )

    internal fun save(
        writeSecret: (String, String) -> Boolean,
        deleteSecret: (String) -> Unit,
        settings: NSUserDefaults,
    ): Boolean {
        if (!writeSecret(TOKEN, token)) return false
        if (!writeSecret(KEY, key)) {
            deleteSecret(TOKEN)
            return false
        }
        settings.setObject(immich, IMMICH)
        settings.setObject(picfort, PICFORT)
        settings.setObject(immich, LAST_IMMICH)
        settings.setObject(picfort, LAST_PICFORT)
        settings.setObject(userId, USER_ID)
        settings.setObject(email, EMAIL)
        return true
    }

    companion object {
        /** The addresses stay after signing out, as on Android: the setup page has them filled in. */
        val lastImmich: String? get() = NSUserDefaults.standardUserDefaults.stringForKey(LAST_IMMICH)
        val lastPicfort: String? get() = NSUserDefaults.standardUserDefaults.stringForKey(LAST_PICFORT)

        fun load(): Connection? {
            val settings = NSUserDefaults.standardUserDefaults
            // The Keychain outlives a deleted app: a new install must not find the old login.
            if (settings.stringForKey(PICFORT) == null) clear()
            return saved()
        }

        /** Without clearing anything: in the background iOS may not let the app read its settings yet. */
        fun saved(): Connection? {
            val settings = NSUserDefaults.standardUserDefaults
            val picfort = settings.stringForKey(PICFORT) ?: return null
            // Nothing is deleted here: the Keychain may only be refusing for a moment.
            val token = Keychain.read(TOKEN)?.takeIf { it.isNotEmpty() } ?: return null
            return Connection(
                immich = settings.stringForKey(IMMICH).orEmpty(),
                picfort = picfort,
                userId = settings.stringForKey(USER_ID).orEmpty(),
                email = settings.stringForKey(EMAIL).orEmpty(),
                token = token,
                key = Keychain.read(KEY).orEmpty(),
            )
        }

        fun clear() {
            Keychain.delete(TOKEN)
            Keychain.delete(KEY)
            listOf(IMMICH, PICFORT, USER_ID, EMAIL).forEach(NSUserDefaults.standardUserDefaults::removeObjectForKey)
        }
    }
}
