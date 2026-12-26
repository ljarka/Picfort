package com.github.ljarka.picfort.ui.join

import com.github.ljarka.picfort.core.model.JoinableServer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import javax.inject.Singleton

/** Servers features add to the family invite (T-148); empty when no feature contributes one. */
@Module
@InstallIn(SingletonComponent::class)
interface JoinModule {
    @Multibinds
    fun joinableServers(): Set<JoinableServer>

    companion object {
        @Singleton
        @Provides
        fun pendingJoinLink() = PendingJoinLink()
    }
}
