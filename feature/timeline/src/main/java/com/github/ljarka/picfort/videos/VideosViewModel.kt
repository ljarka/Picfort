package com.github.ljarka.picfort.videos

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.assets.AssetActions
import com.github.ljarka.picfort.assets.AssetDetailsRepository
import com.github.ljarka.picfort.assets.SelectedAsset
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.database.VideoInsightsDao
import com.github.ljarka.picfort.ui.image.DetailsState
import com.github.ljarka.picfort.ui.timeline.TimelineRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import retrofit2.HttpException

private const val TAG = "VideosViewModel"
private const val VIDEOS_PREFS = "videos"
private const val KEY_CAPTIONS = "captions_on"

/** State of the full-screen TikTok-style pager, kept in the ViewModel so rotation preserves playback. */
data class ActiveReelState(val index: Int, val positionMs: Long = 0L, val isPaused: Boolean = false)

data class VideosUiState(
    val isLoading: Boolean = true,
    val videos: List<VideoItem> = emptyList(),
    val feedMuted: Boolean = true,
    val activeReel: ActiveReelState? = null,
    val scrollFeedToIndex: Int? = null,
    val isBusy: Boolean = false,
    /** Search text over titles, descriptions and transcripts (T-123); [videos] are already filtered. */
    val query: String = "",
    /** Live captions (CC) in the full-screen viewer, remembered between visits. */
    val captionsOn: Boolean = false,
)

private data class PlaybackFlags(
    val feedMuted: Boolean,
    val activeReel: ActiveReelState?,
    val scrollFeedToIndex: Int?,
    val isBusy: Boolean,
    val captionsOn: Boolean,
)

sealed interface VideosEvent {
    data class Message(val text: String) : VideosEvent
    data class Share(val intent: Intent) : VideosEvent
    data class ConfirmLocalTrash(val request: IntentSender) : VideosEvent
}

@HiltViewModel
class VideosViewModel @Inject constructor(
    private val timelineRepository: TimelineRepository,
    private val urlProvider: UrlProvider,
    /** Carries Immich auth headers and cleartext policy for ExoPlayer streams. */
    val okHttpClient: OkHttpClient,
    private val detailsRepository: AssetDetailsRepository,
    private val assetActions: AssetActions,
    private val insightsDao: VideoInsightsDao,
    private val insightsClient: VideoInsightsClient,
    private val json: Json,
    @ApplicationContext context: Context,
) : ViewModel() {

    private val prefs = context.getSharedPreferences(VIDEOS_PREFS, Context.MODE_PRIVATE)
    private val query = MutableStateFlow("")
    private val captionsOn = MutableStateFlow(prefs.getBoolean(KEY_CAPTIONS, false))

    private val feedMuted = MutableStateFlow(true)
    private val activeReel = MutableStateFlow<ActiveReelState?>(null)
    private val scrollFeedToIndex = MutableStateFlow<Int?>(null)
    private val isBusy = MutableStateFlow(false)

    private val _details = MutableStateFlow<DetailsState>(DetailsState.Loading)
    val details: StateFlow<DetailsState> = _details.asStateFlow()

    private val _events = Channel<VideosEvent>(Channel.BUFFERED)
    val events: Flow<VideosEvent> = _events.receiveAsFlow()

    private var pendingLocalTrash: VideoItem? = null

    /** Every video, newest first, with the server's insights and Immich descriptions; null while loading. */
    private val allVideos: Flow<List<VideoItem>?> = combine(
        timelineRepository.index,
        insightsDao.observeAll(),
        insightsDao.observeVideoDescriptions(),
    ) { index, insights, descriptions ->
        index?.let {
            withInsights(
                videos = extractVideos(
                    index = it,
                    thumbnailUrl = { id, type -> urlProvider.getThumbnail(id, type, isVideo = true) },
                    previewUrl = { id, type -> urlProvider.getPreview(id, type, isVideo = true) },
                    videoUrl = { id, type -> urlProvider.getVideo(id, type) },
                ),
                insights = insights.associateBy { insight -> insight.assetId },
                immichDescriptions = descriptions.associate { d -> d.assetId to d.description },
                json = json,
            )
        }
    }

    private val flags: Flow<PlaybackFlags> =
        combine(feedMuted, activeReel, scrollFeedToIndex, isBusy, captionsOn, ::PlaybackFlags)

    val uiState: StateFlow<VideosUiState> = combine(allVideos, query, flags) { all, text, f ->
        val videos = all?.let { filterVideos(it, text) }.orEmpty()
        val clampedReel = f.activeReel?.let { current ->
            if (videos.isEmpty()) null else current.copy(index = current.index.coerceIn(0, videos.lastIndex))
        }
        VideosUiState(
            isLoading = all == null,
            videos = videos,
            feedMuted = f.feedMuted,
            activeReel = clampedReel,
            scrollFeedToIndex = f.scrollFeedToIndex,
            isBusy = f.isBusy,
            query = text,
            captionsOn = f.captionsOn,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VideosUiState())

    init {
        viewModelScope.launch {
            timelineRepository.loadPhoneMediaIfNeeded()
        }
        viewModelScope.launch { refreshInsights() }
    }

    /** Asks the Picfort server once per visit for the transcripts and descriptions of Immich videos. */
    private suspend fun refreshInsights() {
        if (!insightsClient.isConfigured) return
        try {
            val index = timelineRepository.index.filterNotNull().first()
            val ids = index.months.flatMap { month ->
                month.assets.filter { it.isVideo && it.type == AssetType.REMOTE }.map { it.id }
            }
            val items = insightsClient.fetch(ids)
            if (items.isNotEmpty()) insightsDao.upsertAll(items.map { it.toEntity(json) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Video insights refresh failed", e)
        }
    }

    fun setQuery(text: String) {
        query.value = text
    }

    fun toggleCaptions() {
        val on = !captionsOn.value
        captionsOn.value = on
        prefs.edit().putBoolean(KEY_CAPTIONS, on).apply()
    }

    fun toggleFeedMute() {
        feedMuted.value = !feedMuted.value
    }

    fun openReel(index: Int, positionMs: Long) {
        activeReel.value = ActiveReelState(index = index, positionMs = positionMs.coerceAtLeast(0L), isPaused = false)
    }

    fun updateReelPlayback(index: Int, positionMs: Long, isPaused: Boolean) {
        val current = activeReel.value ?: return
        activeReel.value = current.copy(
            index = index,
            positionMs = positionMs.coerceAtLeast(0L),
            isPaused = isPaused,
        )
    }

    fun closeReel(lastIndex: Int) {
        activeReel.value = null
        scrollFeedToIndex.value = lastIndex
    }

    fun onFeedScrolledToTarget() {
        scrollFeedToIndex.value = null
    }

    fun canTrash(video: VideoItem): Boolean = !video.isPartner

    fun loadDetails(video: VideoItem) {
        _details.value = DetailsState.Loading
        viewModelScope.launch {
            _details.value = try {
                DetailsState.Loaded(detailsRepository.load(video.id, video.type, isVideo = true))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DetailsState.Error(
                    if (e is java.io.IOException) "Can't reach the server" else "Couldn't load details",
                )
            }
        }
    }

    fun share(video: VideoItem) {
        if (isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            try {
                val intent = assetActions.shareIntent(
                    listOf(SelectedAsset(video.id, video.type, bucket = 0L, isVideo = true)),
                )
                _events.send(VideosEvent.Share(intent))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Share failed", e)
                _events.send(VideosEvent.Message("Couldn't share video"))
            } finally {
                isBusy.value = false
            }
        }
    }

    fun trash(video: VideoItem) {
        if (isBusy.value || !canTrash(video)) return
        viewModelScope.launch {
            if (video.type == AssetType.LOCAL) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pendingLocalTrash = video
                    val request = assetActions.localTrashRequest(
                        listOf(SelectedAsset(video.id, AssetType.LOCAL, bucket = 0L, isVideo = true)),
                    )
                    _events.send(VideosEvent.ConfirmLocalTrash(request))
                } else {
                    _events.send(VideosEvent.Message("Deleting phone videos needs Android 11 or newer"))
                }
                return@launch
            }
            isBusy.value = true
            val message = try {
                assetActions.deleteRemoteIgnoringGone(listOf(video.id))
                refreshTimelineQuietly()
                "Moved to Immich trash"
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                Log.w(TAG, "Trash failed", e)
                if (e.code() == 400 || e.code() == 403) {
                    "Only the owner can move this video to the trash"
                } else {
                    "Couldn't move to trash"
                }
            } catch (e: Exception) {
                Log.w(TAG, "Trash failed", e)
                if (e is java.io.IOException) "Can't reach the server" else "Couldn't move to trash"
            } finally {
                isBusy.value = false
            }
            _events.send(VideosEvent.Message(message))
        }
    }

    fun onLocalTrashResult(confirmed: Boolean) {
        val video = pendingLocalTrash ?: return
        pendingLocalTrash = null
        if (!confirmed) return
        viewModelScope.launch {
            refreshTimelineQuietly()
            _events.send(VideosEvent.Message("Moved to the phone's trash"))
        }
    }

    private suspend fun refreshTimelineQuietly() {
        try {
            timelineRepository.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Timeline refresh after video trash failed", e)
        }
    }
}
