package com.github.ljarka.picfort.core.model

/**
 * What `:app` tells the family map about the app and the account (T-151). Implemented by
 * `:feature:map`, bound with Hilt. Neither call throws when the server can't be reached.
 */
interface LocationSharing {
    /**
     * Sends my position while Picfort is on screen, about every 15 minutes, until cancelled. People
     * who allowed location only "while using the app" share it this way.
     */
    suspend fun shareWhileOpen()

    /** Deletes my position from the server. Call it before the token is cleared; takes a few seconds at most. */
    suspend fun onSignOut()
}
