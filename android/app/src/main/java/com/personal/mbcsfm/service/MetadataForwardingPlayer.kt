package com.personal.mbcsfm.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.CopyOnWriteArraySet

@OptIn(UnstableApi::class)
class MetadataForwardingPlayer(
    player: Player,
    private val onRequestFreshLivePlay: () -> Unit,
    private val onPauseRequested: () -> Unit
) : ForwardingPlayer(player) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val trackedListeners = CopyOnWriteArraySet<Player.Listener>()

    @Volatile
    private var lastPausedAtMs: Long = 0L

    @Volatile
    private var liveMetadata: MediaMetadata = MediaMetadata.Builder()
        .setTitle("MBC 표준FM")
        .setArtist("95.9 MHz · 생방송")
        .setStation("MBC 표준FM")
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .build()

    override fun getMediaMetadata(): MediaMetadata = liveMetadata

    override fun addListener(listener: Player.Listener) {
        trackedListeners.add(listener)
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        trackedListeners.remove(listener)
        super.removeListener(listener)
    }

    override fun play() {
        if (shouldFetchFreshLiveStream()) {
            onRequestFreshLivePlay()
            return
        }
        if (playbackState == STATE_READY) {
            seekToDefaultPosition()
        }
        super.play()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady) {
            if (shouldFetchFreshLiveStream()) {
                onRequestFreshLivePlay()
                return
            }
            if (playbackState == STATE_READY) {
                seekToDefaultPosition()
            }
            super.setPlayWhenReady(true)
        } else {
            lastPausedAtMs = SystemClock.elapsedRealtime()
            super.setPlayWhenReady(false)
            onPauseRequested()
        }
    }

    override fun pause() {
        lastPausedAtMs = SystemClock.elapsedRealtime()
        super.pause()
        onPauseRequested()
    }

    override fun stop() {
        onPauseRequested()
        super.stop()
    }

    fun playDirectly() {
        lastPausedAtMs = 0L
        super.play()
    }

    fun updateLiveMetadata(metadata: MediaMetadata) {
        if (metadata == liveMetadata) return
        liveMetadata = metadata
        mainHandler.post {
            val events = Player.Events(
                FlagSet.Builder()
                    .add(EVENT_MEDIA_METADATA_CHANGED)
                    .build()
            )
            for (listener in trackedListeners) {
                listener.onMediaMetadataChanged(metadata)
                listener.onEvents(this, events)
            }
        }
    }

    private fun shouldFetchFreshLiveStream(): Boolean {
        if (mediaItemCount == 0) return true
        if (playbackState == STATE_IDLE || playbackState == STATE_ENDED) return true
        val pausedDuration = if (lastPausedAtMs > 0L) {
            SystemClock.elapsedRealtime() - lastPausedAtMs
        } else {
            0L
        }
        return pausedDuration > STALE_PAUSE_THRESHOLD_MS
    }

    companion object {
        private const val STALE_PAUSE_THRESHOLD_MS = 20_000L
    }
}
