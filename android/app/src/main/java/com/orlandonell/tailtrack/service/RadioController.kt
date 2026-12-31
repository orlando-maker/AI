package com.orlandonell.tailtrack.service

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.orlandonell.tailtrack.data.SettingsStore
import com.orlandonell.tailtrack.model.RadioStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.net.URI

/**
 * Plays live airband audio from receivers the pilot owns or has permission to use (for example
 * RTLSDR-Airband streaming through Icecast). TailTrack never plays LiveATC.net feeds in-app:
 * their terms forbid third-party apps tuning their streams, so the app links out instead.
 */
class RadioController(private val context: Context, private val scope: CoroutineScope, private val settings: SettingsStore) {
    private val _streams = MutableStateFlow<List<RadioStream>>(emptyList())
    val streams: StateFlow<List<RadioStream>> = _streams.asStateFlow()
    private val _playing = MutableStateFlow<RadioStream?>(null)
    val playing: StateFlow<RadioStream?> = _playing.asStateFlow()
    private val _buffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _buffering.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _error.asStateFlow()

    private var controller: MediaController? = null

    init { scope.launch { _streams.value = settings.streams.first() } }

    /** Adds a stream; returns false when the address isn't a web URL. */
    fun add(name: String, address: String): Boolean {
        val trimmed = address.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase() !in listOf("http", "https") || uri.host == null) return false
        val label = name.trim().ifEmpty { uri.host ?: "My receiver" }
        _streams.value = _streams.value + RadioStream(name = label, url = trimmed)
        persist(); return true
    }

    fun delete(stream: RadioStream) {
        if (_playing.value?.id == stream.id) stop()
        _streams.value = _streams.value.filterNot { it.id == stream.id }
        persist()
    }

    private fun persist() { val s = _streams.value; scope.launch { settings.saveStreams(s) } }

    fun toggle(stream: RadioStream) { if (_playing.value?.id == stream.id) stop() else play(stream) }

    fun play(stream: RadioStream) {
        stop(); _error.value = null
        withController { c ->
            c.setMediaItem(MediaItem.Builder().setUri(stream.url)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(stream.name).setArtist("TailTrack radio").build()).build())
            c.prepare(); c.play()
            _playing.value = stream; _buffering.value = true
        }
    }

    /** Stops playback and forgets every saved receiver (the saved list is removed from settings by the eraser). */
    fun eraseAll() {
        stop()
        _streams.value = emptyList()
        _error.value = null
    }

    fun stop() {
        controller?.run { stop(); clearMediaItems() }
        _playing.value = null; _buffering.value = false
    }

    private fun withController(block: (MediaController) -> Unit) {
        controller?.let { block(it); return }
        val token = SessionToken(context, ComponentName(context, RadioPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            runCatching { future.get() }.onSuccess { c ->
                c.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) { _buffering.value = state == Player.STATE_BUFFERING }
                    override fun onPlayerError(error: PlaybackException) {
                        _error.value = "Couldn't play that stream. Check the address and that the receiver is on."
                        _playing.value = null; _buffering.value = false
                    }
                })
                controller = c; block(c)
            }.onFailure { _error.value = "Couldn't start audio playback." }
        }, MoreExecutors.directExecutor())
    }
}
