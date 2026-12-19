package com.github.ljarka.picfort.ui.schooljournal

import android.util.Log
import com.github.ljarka.picfort.core.model.JoinServerConfig
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.core.model.NotificationPollTrigger
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

private const val TAG = "SchoolJournalJoin"

/** The school server in a family invite (T-148): same checks as Connect (spec §3), then saved. */
class SchoolJournalJoinableServer @Inject constructor(
    private val api: SchoolJournalApi,
    private val config: SchoolJournalConfigStore,
    private val readState: ReadStateStore,
    private val pollTrigger: NotificationPollTrigger,
) : JoinableServer {
    override val id = "school"
    override val label = "School journal"

    override fun current(): JoinServerConfig? =
        config.connection.value?.let { JoinServerConfig(it.base.toString(), it.key) }

    override suspend fun connect(config: JoinServerConfig): String? {
        val base = normalizeJournalAddress(config.url) ?: return "The school server's address is not valid"
        val connection = Connection(base, config.key.trim())
        return try {
            api.health(base)
            val status = api.status(connection)
            this.config.save(connection)
            readState.ensureStarted(base.toString(), Instant.now(), status.lastEventId)
            pollTrigger.refresh()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: SchoolJournalError) {
            Log.w(TAG, "Join failed: ${e.message}")
            e.userMessage()
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface SchoolJournalJoinModule {
    @Binds
    @IntoSet
    fun joinableServer(impl: SchoolJournalJoinableServer): JoinableServer
}
