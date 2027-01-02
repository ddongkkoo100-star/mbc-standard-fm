package com.personal.mbcsfm.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.personal.mbcsfm.MainActivity
import com.personal.mbcsfm.R
import com.personal.mbcsfm.data.MbcRadioRepository
import com.personal.mbcsfm.data.OnAirMetadataSnapshot
import com.personal.mbcsfm.data.PlaybackStatus
import com.personal.mbcsfm.data.RadioCatalog
import com.personal.mbcsfm.data.RadioStateHolder
import com.personal.mbcsfm.data.RadioStation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class RadioPlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var forwardingPlayer: MetadataForwardingPlayer
    private var mediaSession: MediaSession? = null

    private var streamLoadJob: Job? = null
    private var metadataPollingJob: Job? = null
    private var retryCount = 0

    override fun onCreate() {
        super.onCreate()

        // Restore last selected station
        val savedId = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_STATION_ID, null)
        val initialStation = RadioCatalog.findById(savedId)
        RadioStateHolder.selectStation(initialStation)

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_radio_notification)
            }
        setMediaNotificationProvider(notificationProvider)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        forwardingPlayer = MetadataForwardingPlayer(
            player = exoPlayer,
            onRequestFreshLivePlay = { startFreshLivePlayback() },
            onPauseRequested = { cancelPendingPlayback() }
        )

        exoPlayer.addListener(playerListener)

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setSessionActivity(sessionActivityPendingIntent)
            .setCallback(sessionCallback)
            .build()

        forwardingPlayer.updateLiveMetadata(
            buildMediaMetadata(initialStation, null, null, null)
        )

        startMetadataPolling()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.playbackState == Player.STATE_IDLE) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        metadataPollingJob?.cancel()
        streamLoadJob?.cancel()
        serviceScope.cancel()
        mediaSession?.run {
            release()
            mediaSession = null
        }
        exoPlayer.removeListener(playerListener)
        exoPlayer.release()
        super.onDestroy()
    }

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(SessionCommand(COMMAND_PLAY_LIVE, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_REFRESH_STREAM, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_REFRESH_METADATA, Bundle.EMPTY))
                .add(SessionCommand(COMMAND_SWITCH_STATION, Bundle.EMPTY))
                .build()

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                COMMAND_PLAY_LIVE -> startFreshLivePlayback()
                COMMAND_REFRESH_STREAM -> startFreshLivePlayback(forceRetryReset = true)
                COMMAND_REFRESH_METADATA -> {
                    serviceScope.launch { refreshMetadataOnce(forceSchedule = true) }
                }
                COMMAND_SWITCH_STATION -> {
                    val stationId = args.getString(EXTRA_STATION_ID)
                    val autoPlay = args.getBoolean(EXTRA_AUTO_PLAY, true)
                    switchStation(RadioCatalog.findById(stationId), autoPlay)
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Also covers pauses made by ExoPlayer itself (headphones unplugged, audio focus loss)
            if (!playWhenReady) cancelPendingPlayback()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                retryCount = 0
                RadioStateHolder.updatePlaybackStatus(PlaybackStatus.PLAYING)
            } else {
                when (exoPlayer.playbackState) {
                    Player.STATE_BUFFERING -> RadioStateHolder.updatePlaybackStatus(PlaybackStatus.BUFFERING)
                    Player.STATE_READY -> {
                        if (!exoPlayer.playWhenReady) {
                            RadioStateHolder.updatePlaybackStatus(PlaybackStatus.PAUSED)
                        }
                    }
                    Player.STATE_IDLE, Player.STATE_ENDED -> {
                        if (streamLoadJob?.isActive != true &&
                            RadioStateHolder.uiState.value.playbackStatus != PlaybackStatus.ERROR
                        ) {
                            RadioStateHolder.updatePlaybackStatus(PlaybackStatus.IDLE)
                        }
                    }
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (exoPlayer.playWhenReady) {
                        RadioStateHolder.updatePlaybackStatus(PlaybackStatus.BUFFERING)
                    }
                }
                Player.STATE_READY -> {
                    retryCount = 0
                    if (exoPlayer.playWhenReady) {
                        RadioStateHolder.updatePlaybackStatus(PlaybackStatus.PLAYING)
                    } else {
                        RadioStateHolder.updatePlaybackStatus(PlaybackStatus.PAUSED)
                    }
                }
                Player.STATE_ENDED -> {
                    if (exoPlayer.playWhenReady) {
                        attemptAutoRecover()
                    } else {
                        RadioStateHolder.updatePlaybackStatus(PlaybackStatus.IDLE)
                    }
                }
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // Never resume sound on our own after the user paused; the next play() reconnects
            if (!exoPlayer.playWhenReady) {
                RadioStateHolder.updatePlaybackStatus(PlaybackStatus.PAUSED)
                return
            }
            attemptAutoRecover()
        }
    }

    private fun switchStation(station: RadioStation, autoPlay: Boolean) {
        val current = RadioStateHolder.uiState.value.currentStation
        val isSame = current.id == station.id
        val wasPlaying = exoPlayer.isPlaying

        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_STATION_ID, station.id)
            .apply()

        if (!isSame) {
            RadioStateHolder.selectStation(station)
            forwardingPlayer.updateLiveMetadata(
                buildMediaMetadata(station, null, null, null)
            )
            serviceScope.launch { refreshMetadataOnce(forceSchedule = false) }
        }

        // Silence the previous station right away so it can't keep playing under the new one's name
        val loadedMediaId = exoPlayer.currentMediaItem?.mediaId
        if (loadedMediaId != null && loadedMediaId != mediaIdFor(station)) {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }

        if (autoPlay) {
            if (!isSame || !exoPlayer.isPlaying) {
                startFreshLivePlayback(forceRetryReset = true)
            }
        } else if (!isSame && wasPlaying) {
            startFreshLivePlayback(forceRetryReset = true)
        }
    }

    private fun startFreshLivePlayback(forceRetryReset: Boolean = false) {
        if (forceRetryReset) {
            retryCount = 0
        }
        val targetStation = RadioStateHolder.uiState.value.currentStation
        streamLoadJob?.cancel()
        streamLoadJob = serviceScope.launch {
            RadioStateHolder.updatePlaybackStatus(PlaybackStatus.CONNECTING)

            val streamResult = MbcRadioRepository.fetchLiveStreamUrl(targetStation)
            // Ignore if user switched station while fetching
            if (RadioStateHolder.uiState.value.currentStation.id != targetStation.id) {
                return@launch
            }

            streamResult.onSuccess { streamUrl ->
                val state = RadioStateHolder.uiState.value
                val currentMetadata = buildMediaMetadata(
                    station = targetStation,
                    programTitle = state.currentProgram?.title,
                    songLine = state.currentSong?.displayLine,
                    artworkUrl = state.currentProgram?.imageUrl
                )
                forwardingPlayer.updateLiveMetadata(currentMetadata)

                val mediaItem = MediaItem.Builder()
                    .setMediaId(mediaIdFor(targetStation))
                    .setUri(streamUrl)
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .setMediaMetadata(currentMetadata)
                    .build()

                exoPlayer.setMediaItem(mediaItem)
                exoPlayer.prepare()
                forwardingPlayer.playDirectly()

                // Separate job: cancelling a pending connection must not abort the metadata refresh
                serviceScope.launch { refreshMetadataOnce(forceSchedule = false) }
            }.onFailure {
                attemptAutoRecover(
                    "${targetStation.fullName} 연결에 실패했습니다. 네트워크 상태를 확인하고 다시 시도해 주세요."
                )
            }
        }
    }

    /** Drops any in-flight connection or scheduled reconnect so a pause stays paused. */
    private fun cancelPendingPlayback() {
        streamLoadJob?.cancel()
        streamLoadJob = null
        retryCount = 0
        when (RadioStateHolder.uiState.value.playbackStatus) {
            PlaybackStatus.CONNECTING,
            PlaybackStatus.BUFFERING,
            PlaybackStatus.PLAYING -> RadioStateHolder.updatePlaybackStatus(PlaybackStatus.PAUSED)
            else -> Unit
        }
    }

    private fun mediaIdFor(station: RadioStation): String = "live_${station.id}"

    private fun attemptAutoRecover(
        failureMessage: String = "방송 연결이 끊어졌습니다. 재생 버튼을 눌러 다시 연결해 주세요."
    ) {
        if (retryCount < MAX_AUTO_RETRIES) {
            retryCount += 1
            val backoffMs = retryCount * 1500L
            streamLoadJob?.cancel()
            streamLoadJob = serviceScope.launch {
                RadioStateHolder.updatePlaybackStatus(PlaybackStatus.CONNECTING)
                delay(backoffMs)
                startFreshLivePlayback(forceRetryReset = false)
            }
        } else {
            retryCount = 0
            if (exoPlayer.playbackState != Player.STATE_IDLE) exoPlayer.stop()
            RadioStateHolder.updatePlaybackStatus(PlaybackStatus.ERROR, failureMessage)
        }
    }

    private fun startMetadataPolling() {
        metadataPollingJob?.cancel()
        metadataPollingJob = serviceScope.launch {
            refreshMetadataOnce(forceSchedule = true)
            while (isActive) {
                val intervalMs = if (exoPlayer.isPlaying) {
                    POLL_INTERVAL_PLAYING_MS
                } else {
                    POLL_INTERVAL_IDLE_MS
                }
                delay(intervalMs)
                refreshMetadataOnce(forceSchedule = false)
            }
        }
    }

    private suspend fun refreshMetadataOnce(forceSchedule: Boolean) {
        val station = RadioStateHolder.uiState.value.currentStation
        RadioStateHolder.setRefreshingMetadata(true)
        val result = MbcRadioRepository.fetchOnAirMetadata(
            station = station,
            forceRefreshSchedule = forceSchedule
        )
        result.onSuccess { snapshot ->
            RadioStateHolder.applyMetadataSnapshot(snapshot)
            if (RadioStateHolder.uiState.value.currentStation.id == snapshot.stationId) {
                updateNotificationMetadata(station, snapshot)
            }
        }.onFailure {
            RadioStateHolder.setRefreshingMetadata(false)
        }
    }

    private fun updateNotificationMetadata(
        station: RadioStation,
        snapshot: OnAirMetadataSnapshot
    ) {
        val metadata = buildMediaMetadata(
            station = station,
            programTitle = snapshot.currentProgram?.title,
            songLine = snapshot.currentSong?.displayLine,
            artworkUrl = snapshot.currentProgram?.imageUrl
        )
        forwardingPlayer.updateLiveMetadata(metadata)
    }

    private fun buildMediaMetadata(
        station: RadioStation,
        programTitle: String?,
        songLine: String?,
        artworkUrl: String?
    ): MediaMetadata {
        val title = programTitle?.takeIf { it.isNotBlank() } ?: station.fullName
        val artist = if (!songLine.isNullOrBlank()) {
            "♬ $songLine"
        } else {
            "${station.fullName} · ${station.frequency}"
        }

        val builder = MediaMetadata.Builder()
            .setTitle(title)
            .setDisplayTitle(title)
            .setArtist(artist)
            .setSubtitle(artist)
            .setStation(station.fullName)
            .setIsBrowsable(false)
            .setIsPlayable(true)

        if (!artworkUrl.isNullOrBlank()) {
            runCatching { Uri.parse(artworkUrl) }.getOrNull()?.let { uri ->
                builder.setArtworkUri(uri)
            }
        }
        return builder.build()
    }

    companion object {
        const val COMMAND_PLAY_LIVE = "com.personal.mbcsfm.PLAY_LIVE"
        const val COMMAND_REFRESH_STREAM = "com.personal.mbcsfm.REFRESH_STREAM"
        const val COMMAND_REFRESH_METADATA = "com.personal.mbcsfm.REFRESH_METADATA"
        const val COMMAND_SWITCH_STATION = "com.personal.mbcsfm.SWITCH_STATION"

        const val EXTRA_STATION_ID = "station_id"
        const val EXTRA_AUTO_PLAY = "auto_play"

        const val PREFS_NAME = "korea_radio_prefs"
        const val KEY_LAST_STATION_ID = "last_station_id"

        private const val MAX_AUTO_RETRIES = 5
        private const val POLL_INTERVAL_PLAYING_MS = 20_000L
        private const val POLL_INTERVAL_IDLE_MS = 45_000L
    }
}
