package com.personal.mbcsfm

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.personal.mbcsfm.data.MbcRadioRepository
import com.personal.mbcsfm.data.PlaybackStatus
import com.personal.mbcsfm.data.RadioCatalog
import com.personal.mbcsfm.data.RadioStateHolder
import com.personal.mbcsfm.data.RadioStation
import com.personal.mbcsfm.service.RadioPlaybackService
import com.personal.mbcsfm.ui.MbcRadioTheme
import com.personal.mbcsfm.ui.RadioPlayerScreen
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var pendingPlayOnConnect = false
    private var pendingSwitchStationId: String? = null

    private lateinit var audioManager: AudioManager
    private val volumeFractionState = mutableFloatStateOf(0.5f)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Playback works regardless; notification shows if granted */ }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            syncVolumeFromSystem()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        volumeControlStream = AudioManager.STREAM_MUSIC
        syncVolumeFromSystem()

        requestNotificationPermissionIfNeeded()

        // Restore last station immediately for instant UI display
        val savedId = getSharedPreferences(
            RadioPlaybackService.PREFS_NAME,
            Context.MODE_PRIVATE
        ).getString(RadioPlaybackService.KEY_LAST_STATION_ID, null)
        val initialStation = RadioCatalog.findById(savedId)
        if (RadioStateHolder.uiState.value.playbackStatus == PlaybackStatus.IDLE) {
            RadioStateHolder.selectStation(initialStation)
        }

        lifecycleScope.launch {
            val station = RadioStateHolder.uiState.value.currentStation
            RadioStateHolder.setRefreshingMetadata(true)
            MbcRadioRepository.fetchOnAirMetadata(station, forceRefreshSchedule = false)
                .onSuccess { RadioStateHolder.applyMetadataSnapshot(it) }
                .onFailure { RadioStateHolder.setRefreshingMetadata(false) }
        }

        setContent {
            MbcRadioTheme {
                val uiState by RadioStateHolder.uiState.collectAsState()
                RadioPlayerScreen(
                    uiState = uiState,
                    volumeFraction = volumeFractionState.floatValue,
                    onSelectStation = ::handleSelectStation,
                    onTogglePlayPause = ::handleTogglePlayPause,
                    onReconnectLive = ::handleReconnectLive,
                    onRefreshMetadata = ::handleRefreshMetadata,
                    onVolumeChange = ::handleVolumeChange
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        connectMediaController()
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        ContextCompat.registerReceiver(
            this,
            volumeReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        syncVolumeFromSystem()
    }

    override fun onStop() {
        runCatching { unregisterReceiver(volumeReceiver) }
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        super.onStop()
    }

    private fun connectMediaController() {
        val sessionToken = SessionToken(
            this,
            ComponentName(this, RadioPlaybackService::class.java)
        )
        val future = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching {
                    val controller = future.get()
                    mediaController = controller

                    val pendingStation = pendingSwitchStationId
                    if (pendingStation != null) {
                        pendingSwitchStationId = null
                        pendingPlayOnConnect = false
                        sendSwitchStationCommand(controller, pendingStation, autoPlay = true)
                    } else if (pendingPlayOnConnect) {
                        pendingPlayOnConnect = false
                        controller.sendCustomCommand(
                            SessionCommand(RadioPlaybackService.COMMAND_PLAY_LIVE, Bundle.EMPTY),
                            Bundle.EMPTY
                        )
                    }
                }
            },
            MoreExecutors.directExecutor()
        )
    }

    private fun handleSelectStation(station: RadioStation) {
        val controller = mediaController
        if (controller != null) {
            sendSwitchStationCommand(controller, station.id, autoPlay = true)
        } else {
            RadioStateHolder.selectStation(station)
            pendingSwitchStationId = station.id
            if (controllerFuture == null) {
                connectMediaController()
            }
        }
    }

    private fun sendSwitchStationCommand(
        controller: MediaController,
        stationId: String,
        autoPlay: Boolean
    ) {
        val args = Bundle().apply {
            putString(RadioPlaybackService.EXTRA_STATION_ID, stationId)
            putBoolean(RadioPlaybackService.EXTRA_AUTO_PLAY, autoPlay)
        }
        controller.sendCustomCommand(
            SessionCommand(RadioPlaybackService.COMMAND_SWITCH_STATION, Bundle.EMPTY),
            args
        )
    }

    private fun handleTogglePlayPause() {
        val controller = mediaController ?: run {
            pendingPlayOnConnect = true
            if (controllerFuture == null) {
                connectMediaController()
            }
            return
        }
        val status = RadioStateHolder.uiState.value.playbackStatus
        if (controller.isPlaying ||
            status == PlaybackStatus.PLAYING ||
            status == PlaybackStatus.BUFFERING ||
            status == PlaybackStatus.CONNECTING
        ) {
            controller.pause()
        } else {
            controller.sendCustomCommand(
                SessionCommand(RadioPlaybackService.COMMAND_PLAY_LIVE, Bundle.EMPTY),
                Bundle.EMPTY
            )
        }
    }

    private fun handleReconnectLive() {
        val controller = mediaController ?: return
        controller.sendCustomCommand(
            SessionCommand(RadioPlaybackService.COMMAND_REFRESH_STREAM, Bundle.EMPTY),
            Bundle.EMPTY
        )
    }

    private fun handleRefreshMetadata() {
        val controller = mediaController
        if (controller != null) {
            controller.sendCustomCommand(
                SessionCommand(RadioPlaybackService.COMMAND_REFRESH_METADATA, Bundle.EMPTY),
                Bundle.EMPTY
            )
        } else {
            lifecycleScope.launch {
                val station = RadioStateHolder.uiState.value.currentStation
                RadioStateHolder.setRefreshingMetadata(true)
                MbcRadioRepository.fetchOnAirMetadata(station, forceRefreshSchedule = true)
                    .onSuccess { RadioStateHolder.applyMetadataSnapshot(it) }
                    .onFailure { RadioStateHolder.setRefreshingMetadata(false) }
            }
        }
    }

    private fun handleVolumeChange(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        volumeFractionState.floatValue = clamped
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val targetVol = (clamped * maxVol).roundToInt().coerceIn(0, maxVol)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
    }

    private fun syncVolumeFromSystem() {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeFractionState.floatValue = (curVol.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
