package dev.jianpan.playback

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dev.jianpan.CloudApp
import dev.jianpan.CloudTheme
import dev.jianpan.applyCloudWindowTheme
import dev.jianpan.core.Node
import dev.jianpan.enableCloudEdgeToEdge
import org.json.JSONObject

class MusicActivity : ComponentActivity() {
    private lateinit var connection: ListenableFuture<MediaController>
    private var player by mutableStateOf<Player?>(null)
    private var failed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        applyCloudWindowTheme()
        super.onCreate(savedInstanceState)
        enableCloudEdgeToEdge()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        connection = MediaController.Builder(this, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (!isChangingConfigurations && !isFinishing && !isDestroyed) finish()
                }
            })
            .buildAsync()
        connection.addListener({
            if (isDestroyed || isFinishing) return@addListener
            runCatching {
                connection.get()
                val active = checkNotNull(PlaybackService.musicPlayer())
                val app = application as CloudApp
                val current = active.currentMediaItem.musicTrack
                val node = intent.getStringExtra("node")?.let { Node.from(JSONObject(it)) }
                if (node == null || savedInstanceState != null && current != null) {
                    if (current?.belongsTo(app) != true) {
                        finish()
                        return@addListener
                    }
                } else {
                    val owner = intent.getStringExtra("owner").orEmpty()
                    check(owner.isNotBlank() && owner == app.session.accountId() &&
                        node.provider == app.profile.provider.id && node.audio && !node.video && !node.directory)
                    val queue = app.browsePlaybackQueue?.takeIf {
                        it.token == intent.getStringExtra("queueToken") && it.owner == owner && it.profile == app.profile.id
                    } ?: BrowsePlaybackQueue(owner, app.profile.id, listOf(node))
                    val index = queue.items.indexOfFirst { it.path == node.path && it.id == node.id }
                    check(index >= 0)
                    active.playMusic(app, queue, index)
                }
                player = active
            }.onFailure { failed = true }
        }, ContextCompat.getMainExecutor(this))
        setContent {
            CloudTheme {
                MusicScreen(player, failed, ::finish)
                SleepExitDialog()
            }
        }
    }

    override fun onDestroy() {
        MediaController.releaseFuture(connection)
        super.onDestroy()
    }
}
