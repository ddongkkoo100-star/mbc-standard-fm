package com.personal.mbcsfm.data

data class ProgramInfo(
    val title: String,
    val startTime: String,      // "HHMM", e.g., "0905" or "2500"
    val endTime: String,        // "HHMM", e.g., "1100" or "2400"
    val liveDay: String = "",
    val imageUrl: String = "",
    val runningMinutes: Int = 60,
    val subtitle: String = "",
    val broadCastId: String = "",
    val kbsSource: String = "",
    val kbsSname: String = "",
    val kbsStype: String = ""
) {
    val startMinutes: Int
        get() = parseHhMm(startTime)

    val endMinutes: Int
        get() {
            val raw = parseHhMm(endTime)
            return if (raw <= startMinutes) startMinutes + runningMinutes.coerceAtLeast(1) else raw
        }

    val formattedTimeRange: String
        get() = "${formatDisplayHhMm(startTime)} ~ ${formatEndHhMm(endTime)}"

    companion object {
        fun parseHhMm(hhmm: String): Int {
            val clean = hhmm.replace(":", "").trim()
            if (clean.length < 4) return 0
            val h = clean.substring(0, 2).toIntOrNull() ?: 0
            val m = clean.substring(2, 4).toIntOrNull() ?: 0
            return h * 60 + m
        }

        fun formatHhMm(hhmm: String): String {
            val clean = hhmm.replace(":", "").trim()
            if (clean.length < 4) return hhmm
            val h = clean.substring(0, 2).toIntOrNull() ?: return hhmm
            val m = clean.substring(2, 4).toIntOrNull() ?: return hhmm
            val normalizedH = h % 24
            return "%02d:%02d".format(normalizedH, m)
        }

        fun formatDisplayHhMm(hhmm: String): String = formatHhMm(hhmm)

        fun formatEndHhMm(hhmm: String): String {
            val clean = hhmm.replace(":", "").trim()
            if (clean == "0000" || clean == "2400") return "24:00"
            return formatHhMm(clean)
        }
    }
}

data class CurrentSongInfo(
    val logCd: String,
    val rawText: String,
    val title: String,
    val artist: String,
    val regDate: String,
    val sourceTag: String = ""
) {
    val displayLine: String
        get() = if (artist.isNotBlank()) "$title - $artist" else title
}

data class PlaylistSongItem(
    val order: Int,
    val title: String,
    val artist: String,
    val timeLabel: String
)

data class StationPlaylistSnapshot(
    val stationId: String,
    val programTitle: String,
    val dateLabel: String,
    val isRealtime: Boolean,
    val currentSong: PlaylistSongItem?,
    val items: List<PlaylistSongItem>,
    val note: String = "",
    val notice: String = "",
    val sourceUrl: String = ""
)

enum class PlaybackStatus {
    IDLE,
    CONNECTING,
    BUFFERING,
    PLAYING,
    PAUSED,
    ERROR
}

data class OnAirUiState(
    val currentStation: RadioStation = RadioCatalog.defaultStation,
    val playbackStatus: PlaybackStatus = PlaybackStatus.IDLE,
    val currentProgram: ProgramInfo? = null,
    val nextProgram: ProgramInfo? = null,
    val todaySchedule: List<ProgramInfo> = emptyList(),
    val programProgress: Float = 0f,
    val currentSong: CurrentSongInfo? = null,
    val recentSongs: List<CurrentSongInfo> = emptyList(),
    val lastUpdatedTime: String = "",
    val errorMessage: String? = null,
    val isRefreshingMetadata: Boolean = false
)
