package com.github.ljarka.picfort.backup.share

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.ServerUrlStore
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * "Share → Upload to Picfort" from a file manager or gallery (T-119). No screen of its own:
 * copies the shared photos and videos, hands them to [ShareUploadWorker] and closes.
 */
@AndroidEntryPoint
class ShareUploadActivity : ComponentActivity() {

    @Inject lateinit var sharedFiles: SharedFiles

    @Inject lateinit var accessTokenStore: AccessTokenStore

    @Inject lateinit var serverUrlStore: ServerUrlStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return finish() // copying was cut off by a restart; nothing to resume
        if (!accessTokenStore.hasData() || !serverUrlStore.hasData()) {
            toast("Log in to Picfort first")
            return finish()
        }
        val uris = sharedUris(intent)
        if (uris.isEmpty()) return finish()
        toast(if (uris.size == 1) "Uploading to Picfort…" else "Uploading ${uris.size} files to Picfort…")
        lifecycleScope.launch {
            val dir = sharedFiles.stage(uris, intent.type)
            if (dir == null) {
                toast("Only photos and videos can be uploaded")
            } else {
                ShareUploadWorker.enqueue(applicationContext, dir)
            }
            finish()
        }
    }

    private fun toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
}

private fun sharedUris(intent: Intent): List<Uri> = when (intent.action) {
    Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))

    Intent.ACTION_SEND_MULTIPLE ->
        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()

    else -> emptyList()
}
