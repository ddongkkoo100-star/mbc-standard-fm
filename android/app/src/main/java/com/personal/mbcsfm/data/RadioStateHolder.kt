package com.personal.mbcsfm.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object RadioStateHolder {
    private val _uiState = MutableStateFlow(OnAirUiState())
    val uiState: StateFlow<OnAirUiState> = _uiState.asStateFlow()

    fun selectStation(station: RadioStation) {
        _uiState.update { current ->
            if (current.currentStation.id == station.id) {
                current
            } else {
                current.copy(
                    currentStation = station,
                    currentProgram = null,
                    nextProgram = null,
                    todaySchedule = emptyList(),
                    programProgress = 0f,
                    currentSong = null,
                    recentSongs = emptyList(),
                    errorMessage = null,
                    isRefreshingMetadata = true
                )
            }
        }
    }

    fun updatePlaybackStatus(status: PlaybackStatus, errorMessage: String? = null) {
        _uiState.update {
            it.copy(
                playbackStatus = status,
                errorMessage = if (status == PlaybackStatus.ERROR) errorMessage else null
            )
        }
    }

    fun setRefreshingMetadata(refreshing: Boolean) {
        _uiState.update { it.copy(isRefreshingMetadata = refreshing) }
    }

    fun applyMetadataSnapshot(snapshot: OnAirMetadataSnapshot) {
        _uiState.update { current ->
            // Drop stale responses from a previously selected station
            if (current.currentStation.id != snapshot.stationId) {
                return@update current
            }

            val updatedHistory = if (snapshot.currentSong != null) {
                val song = snapshot.currentSong
                val existing = current.recentSongs.filterNot {
                    it.logCd == song.logCd || it.displayLine == song.displayLine
                }
                (listOf(song) + existing).take(15)
            } else {
                current.recentSongs
            }

            current.copy(
                currentProgram = snapshot.currentProgram,
                nextProgram = snapshot.nextProgram,
                todaySchedule = snapshot.todaySchedule,
                programProgress = snapshot.programProgress,
                currentSong = snapshot.currentSong,
                recentSongs = updatedHistory,
                lastUpdatedTime = snapshot.updatedTimeLabel,
                isRefreshingMetadata = false
            )
        }
    }
}
