package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.ImmichUser
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.ui.family.FamilyApi
import com.github.ljarka.picfort.ui.family.FamilyRepository
import com.github.ljarka.picfort.ui.family.PeopleSource
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.Json

/**
 * The family on an iPhone: the [repository] shared with Android, and Immich's people, which Android has from its
 * timeline sync. Without a connection it is the last one, from [saved].
 */
internal class IosFamily(
    server: PicfortServer,
    private val immichUsers: suspend () -> List<ImmichUser>?,
    people: PeopleSource,
    private val saved: SavedFamily,
    immich: String,
    override val myId: String,
) : FamilyMemberProvider {
    private val users = MutableStateFlow(saved.users)
    private val refreshing = Mutex()

    val repository = FamilyRepository(
        backend = FamilyApi(server, Json { ignoreUnknownKeys = true }),
        people = people,
        offline = saved,
        immichUsers = users,
        immichServerUrl = { immich },
        currentUserId = { myId },
        syncImmichUsers = ::refreshUsers,
    )

    override val members: Flow<List<FamilyMember>> get() = repository.members
    override val allMembers: Flow<List<FamilyMember>> get() = repository.allMembers
    override val hiddenIds: Flow<Set<String>> get() = repository.hiddenIds
    override val myPersonIds: Flow<Map<String, String>> get() = repository.myPersonIds

    /** Asks both servers; what one of them doesn't say stays as it was. */
    override suspend fun refresh(): PicfortServerException? {
        // The tabs and the detail ask on their own: one at a time is enough.
        if (!refreshing.tryLock()) return null
        try {
            return coroutineScope {
                // While nobody is known, the repository asks for them itself, first.
                if (users.value != null) launch { refreshUsers() }
                repository.refresh()
            }
        } finally {
            refreshing.unlock()
        }
    }

    private suspend fun refreshUsers() {
        val now = immichUsers() ?: return
        users.value = now
        saved.saveUsers(now)
    }
}
