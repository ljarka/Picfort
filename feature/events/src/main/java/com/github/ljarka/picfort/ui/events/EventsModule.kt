package com.github.ljarka.picfort.ui.events

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.DayPhotosProvider
import com.github.ljarka.picfort.core.model.EventAlbumsProvider
import com.github.ljarka.picfort.core.model.FamilyEventsProvider
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.WishlistItem
import com.github.ljarka.picfort.core.model.WishlistProvider
import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.ui.events.reminders.EventReminderUi
import com.github.ljarka.picfort.ui.events.reminders.ReminderChoice
import com.github.ljarka.picfort.ui.events.reminders.ReminderStore
import com.github.ljarka.picfort.ui.events.reminders.reminderStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.toJavaLocalDate
import kotlinx.serialization.json.Json

/** Creates the classes of Events shared with iOS: they carry no Hilt annotations (ADR 0028). */
@Module
@InstallIn(SingletonComponent::class)
abstract class EventsModule {
    @Binds
    abstract fun familyEventsProvider(impl: EventsRepository): FamilyEventsProvider

    companion object {
        @Provides
        @Singleton
        fun repository(server: PicfortServerClient, json: Json): EventsRepository =
            EventsRepository(EventsApi(server, json))

        @Provides
        @Singleton
        fun reminders(@ApplicationContext context: Context): ReminderStore = reminderStore(context)
    }
}

@HiltViewModel
class EventsListHiltViewModel @Inject constructor(
    repository: EventsRepository,
    family: FamilyMemberProvider,
    eventAlbums: EventAlbumsProvider,
    server: PicfortServerClient,
) : EventsListViewModel(repository, family, eventAlbums, server)

@HiltViewModel
class EventFormHiltViewModel @Inject constructor(
    repository: EventsRepository,
    family: FamilyMemberProvider,
    eventAlbums: EventAlbumsProvider,
    savedState: SavedStateHandle,
) : EventFormViewModel(repository, family, eventAlbums, savedState.get<Long>("eventId")?.takeIf { it > 0L })

/** The shared detail plus what only Android has: reminders, gift ideas and birthday photos. */
@HiltViewModel
class EventDetailHiltViewModel @Inject constructor(
    repository: EventsRepository,
    private val family: FamilyMemberProvider,
    private val dayPhotos: DayPhotosProvider,
    private val reminders: ReminderStore,
    private val wishlist: WishlistProvider,
    eventAlbums: EventAlbumsProvider,
    savedState: SavedStateHandle,
) : EventDetailViewModel(repository, family, eventAlbums, savedState.get<Long>("eventId") ?: 0L) {

    /** The viewer's collection key for this event's photos. */
    val photoSource: String get() = "event:$eventId"

    private val birthdayPhotos = MutableStateFlow<BirthdayPhotosUi?>(null)

    val extras: StateFlow<EventDetailExtras> = combine(
        birthdayPhotos,
        wishlist.items,
        reminders.defaults,
        reminders.choices,
    ) { photos, gifts, defaults, choices ->
        EventDetailExtras(
            birthdayPhotos = photos,
            // This phone's reminder for the event (T-039); the scheduler re-plans on a change.
            reminder = EventReminderUi(choices[eventId] ?: ReminderChoice.Default, defaults),
            wishlistItems = gifts.filter { it.eventId == eventId },
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        EventDetailExtras(
            reminder = EventReminderUi(
                reminders.choices.value[eventId] ?: ReminderChoice.Default,
                reminders.defaults.value,
            ),
        ),
    )

    init {
        viewModelScope.launch {
            // Birthday photos (T-055): reloaded when the birth date or the day changes.
            state.map { st ->
                st.event?.let { birthdayDays(it, st.today.toJavaLocalDate()) }.orEmpty() to st.event?.birthdayOf
            }
                .distinctUntilChanged()
                .collectLatest { (days, memberId) ->
                    if (days.isEmpty() || memberId == null) {
                        birthdayPhotos.value = null
                        return@collectLatest
                    }
                    birthdayPhotos.update { (it ?: BirthdayPhotosUi()).copy(loading = true) }
                    val photos = runCatching { dayPhotos.photosOn(days.map { it.first }.toSet(), photoSource) }
                        .getOrDefault(emptyList())
                    birthdayPhotos.value = BirthdayPhotosUi(false, birthdayYears(days, photos))
                }
        }
    }

    override fun load() {
        viewModelScope.launch { wishlist.refresh() }
        super.load()
    }

    fun setReminder(choice: ReminderChoice) = reminders.setChoice(eventId, choice)

    fun toggleWishlistBought(item: WishlistItem) {
        viewModelScope.launch {
            runCatching { wishlist.setBought(item.id, !item.bought) }.onFailure { showMessage(it.message) }
        }
    }

    fun toggleWishlistReserve(item: WishlistItem) {
        viewModelScope.launch {
            val next = if (item.reservedBy == null) family.myId else null
            runCatching { wishlist.setReservedBy(item.id, next) }.onFailure { showMessage(it.message) }
        }
    }
}
