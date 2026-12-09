package com.github.ljarka.picfort

import android.app.Application
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.video.VideoFrameDecoder
import com.github.ljarka.picfort.backup.BackupScheduler
import com.github.ljarka.picfort.crash.CrashRecorder
import com.github.ljarka.picfort.crash.CrashUploadScheduler
import com.github.ljarka.picfort.local.LocalThumbnailFetcherFactory
import com.github.ljarka.picfort.ui.events.reminders.ReminderScheduler
import com.github.ljarka.picfort.ui.schooljournal.SchoolJournalNotifyScheduler
import com.github.ljarka.picfort.ui.wall.WallReactionNotifyScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import okhttp3.OkHttpClient

@HiltAndroidApp
class PicfortApplication :
    Application(),
    Configuration.Provider {
    @Inject
    lateinit var okHttpClient: OkHttpClient

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var backupScheduler: BackupScheduler

    @Inject
    lateinit var reminderScheduler: ReminderScheduler

    @Inject
    lateinit var schoolJournalNotifyScheduler: SchoolJournalNotifyScheduler

    @Inject
    lateinit var wallReactionNotifyScheduler: WallReactionNotifyScheduler

    @Inject
    lateinit var crashUploadScheduler: CrashUploadScheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        CrashRecorder(
            crashesDir = CrashRecorder.defaultDir(this),
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
        ).install()
        crashUploadScheduler.start() // upload pending crashes & ANRs (T-116, ADR 0021)
        backupScheduler.apply() // keep the periodic backup in sync with settings
        reminderScheduler.start() // event reminders follow the events (T-039)
        schoolJournalNotifyScheduler.start() // school journal notifications (T-082, ADR 0017)
        wallReactionNotifyScheduler.start() // first reaction on my wall posts (T-084)
        SingletonImageLoader.setSafe { context ->
            ImageLoader.Builder(context)
                .components {
                    add(LocalThumbnailFetcherFactory()) // phone photos/videos in the grid
                    add(VideoFrameDecoder.Factory()) // video frames before Android 10
                    // Animated GIF memes on the Family Wall (T-147).
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        add(AnimatedImageDecoder.Factory())
                    } else {
                        add(GifDecoder.Factory())
                    }
                    add(
                        OkHttpNetworkFetcherFactory(
                            callFactory = { okHttpClient },
                        ),
                    )
                }
                .build()
        }
    }
}
