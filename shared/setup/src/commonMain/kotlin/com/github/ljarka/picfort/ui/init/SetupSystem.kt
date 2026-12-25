package com.github.ljarka.picfort.ui.init

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerCheck
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.JoinedFamily

/** "Will connect to https://photos.example.com": what a typed address becomes, or null when it isn't one. */
interface SetupAddresses {
    fun immichTarget(address: String): String?
    fun picfortTarget(address: String): String?
}

/** What the setup page asks of the phone: calling the servers and keeping the login, each system in its own way. */
interface SetupSystem : SetupAddresses {
    /** The page as it opens. */
    fun start(): SetupUi

    /** Redeems the one-time code in [link]. Throws a [PicfortServerException]. */
    suspend fun join(link: JoinLink): JoinedFamily

    /** Is Immich at [url], an [immichTarget]? Null, or what to say when it isn't. */
    suspend fun checkImmich(url: String): String?

    /** Signs in to the Immich that [checkImmich] found. Null, or what to say when it failed. */
    suspend fun signIn(url: String, email: String, password: String): String?

    /** Forgets the login: the person wants another account or server. */
    fun signOut()

    suspend fun checkPicfort(address: String, apiKey: String): ServerCheck

    fun savePicfort(address: String, apiKey: String)

    /** The person saved a Picfort server or went on without one. */
    fun onPicfortAnswered() = Unit

    /** Immich's address at home, from the invite. */
    fun saveHomeAddress(url: String) = Unit
}
