package com.github.ljarka.picfort.ui.school

import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.SchoolAssistantProvider
import com.github.ljarka.picfort.core.model.SchoolMembership
import com.github.ljarka.picfort.core.network.PicfortServerClient
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json

/** Creates School's classes shared with iOS: they carry no Hilt annotations (ADR 0028). */
@Module
@InstallIn(SingletonComponent::class)
abstract class SchoolModule {
    @Binds
    abstract fun offlineCopy(file: FileSchoolOfflineCopy): SchoolOfflineCopy

    @Binds
    abstract fun selectedChild(preferences: SavedSelectedChild): SelectedChild

    @Binds
    abstract fun assistant(impl: SchoolAssistantImpl): SchoolAssistantProvider

    companion object {
        @Provides
        @Singleton
        fun repository(server: PicfortServerClient, json: Json, offline: SchoolOfflineCopy): SchoolRepository =
            SchoolRepository(SchoolApi(server, json), offline)

        @Provides
        @Singleton
        fun membership(repository: SchoolRepository): SchoolMembership = SchoolMembershipImpl(repository)
    }
}

/** [SchoolViewModel] with what Hilt gives it on Android. */
@HiltViewModel
class SchoolHiltViewModel @Inject constructor(
    repository: SchoolRepository,
    server: PicfortServerClient,
    familyMembers: FamilyMemberProvider,
    selectedChild: SelectedChild,
) : SchoolViewModel(repository, server, familyMembers, selectedChild)
