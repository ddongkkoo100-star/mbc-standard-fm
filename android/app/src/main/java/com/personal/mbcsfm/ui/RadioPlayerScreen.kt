package com.personal.mbcsfm.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.personal.mbcsfm.data.Broadcaster
import com.personal.mbcsfm.data.CurrentSongInfo
import com.personal.mbcsfm.data.MbcRadioRepository
import com.personal.mbcsfm.data.OnAirUiState
import com.personal.mbcsfm.data.PlaybackStatus
import com.personal.mbcsfm.data.ProgramInfo
import com.personal.mbcsfm.data.RadioCatalog
import com.personal.mbcsfm.data.RadioStation
import com.personal.mbcsfm.data.StationPlaylistSnapshot

private fun broadcasterAccent(broadcaster: Broadcaster): Color = when (broadcaster) {
    Broadcaster.MBC -> AccentSky
    Broadcaster.KBS -> Color(0xFF60A5FA)
    Broadcaster.SBS -> Color(0xFF2DD4BF)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioPlayerScreen(
    uiState: OnAirUiState,
    volumeFraction: Float,
    onSelectStation: (RadioStation) -> Unit,
    onTogglePlayPause: () -> Unit,
    onReconnectLive: () -> Unit,
    onRefreshMetadata: () -> Unit,
    onVolumeChange: (Float) -> Unit
) {
    var showScheduleSheet by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(uiState.currentStation.broadcaster) }

    LaunchedEffect(uiState.currentStation.broadcaster) {
        selectedTab = uiState.currentStation.broadcaster
    }

    val station = uiState.currentStation
    val accent = broadcasterAccent(station.broadcaster)
    val isPlaying = uiState.playbackStatus == PlaybackStatus.PLAYING
    val isLoading = uiState.playbackStatus == PlaybackStatus.CONNECTING ||
        uiState.playbackStatus == PlaybackStatus.BUFFERING

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0E1729),
                        BgMidnight,
                        Color(0xFF080C15)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TopHeaderBar(
                station = station,
                isPlaying = isPlaying,
                isRefreshing = uiState.isRefreshingMetadata,
                onOpenSchedule = { showScheduleSheet = true },
                onRefresh = onRefreshMetadata
            )

            Spacer(modifier = Modifier.height(12.dp))

            StationSelectorSection(
                selectedBroadcaster = selectedTab,
                activeStation = station,
                onSelectBroadcaster = { selectedTab = it },
                onSelectStation = onSelectStation
            )

            Spacer(modifier = Modifier.height(14.dp))

            ProgramHeroCard(
                station = station,
                program = uiState.currentProgram,
                nextProgram = uiState.nextProgram,
                progress = uiState.programProgress,
                accent = accent,
                isPlaying = isPlaying
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (station.supportsSongApi) {
                CurrentSongCard(
                    currentSong = uiState.currentSong,
                    isPlaying = isPlaying,
                    accent = accent,
                    lastUpdatedTime = uiState.lastUpdatedTime
                )
            } else {
                BroadcastInfoCard(
                    station = station,
                    program = uiState.currentProgram,
                    accent = accent,
                    lastUpdatedTime = uiState.lastUpdatedTime
                )
            }

            if (uiState.errorMessage != null) {
                Spacer(modifier = Modifier.height(10.dp))
                ErrorBanner(
                    message = uiState.errorMessage,
                    accent = accent,
                    onRetry = onReconnectLive
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            PlaybackControlSection(
                status = uiState.playbackStatus,
                isPlaying = isPlaying,
                isLoading = isLoading,
                accent = accent,
                onTogglePlayPause = onTogglePlayPause,
                onReconnectLive = onReconnectLive
            )

            Spacer(modifier = Modifier.height(16.dp))

            VolumeControlBar(
                volumeFraction = volumeFraction,
                accent = accent,
                onVolumeChange = onVolumeChange
            )

            if (station.supportsSongApi &&
                (uiState.recentSongs.size > 1 ||
                    (uiState.recentSongs.isNotEmpty() && uiState.currentSong == null))
            ) {
                Spacer(modifier = Modifier.height(16.dp))
                RecentSongsCard(songs = uiState.recentSongs)
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }

    if (showScheduleSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
        ModalBottomSheet(
            onDismissRequest = { showScheduleSheet = false },
            sheetState = sheetState,
            containerColor = BgSurface,
            contentColor = TextPrimary
        ) {
            TodayScheduleSheetContent(
                activeStation = station,
                activeSchedule = uiState.todaySchedule,
                activeCurrentProgram = uiState.currentProgram,
                isPlaying = isPlaying,
                onTuneStation = { target ->
                    onSelectStation(target)
                    showScheduleSheet = false
                }
            )
        }
    }
}

@Composable
private fun TopHeaderBar(
    station: RadioStation,
    isPlaying: Boolean,
    isRefreshing: Boolean,
    onOpenSchedule: () -> Unit,
    onRefresh: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            OnAirBadge(isPlaying = isPlaying)
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = station.fullName,
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${station.frequency} · 광고 없음",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onOpenSchedule) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = "오늘 편성표",
                    tint = TextPrimary
                )
            }
            IconButton(onClick = onRefresh, enabled = !isRefreshing) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = AccentSky
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "방송 정보 새로고침",
                        tint = TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun StationSelectorSection(
    selectedBroadcaster: Broadcaster,
    activeStation: RadioStation,
    onSelectBroadcaster: (Broadcaster) -> Unit,
    onSelectStation: (RadioStation) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Broadcaster segmented tabs (MBC | KBS | SBS)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = BgSurface,
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Broadcaster.entries.forEach { broadcaster ->
                    val isTabSelected = broadcaster == selectedBroadcaster
                    val isPlayingHere = activeStation.broadcaster == broadcaster
                    val tabAccent = broadcasterAccent(broadcaster)

                    Surface(
                        onClick = { onSelectBroadcaster(broadcaster) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isTabSelected) tabAccent.copy(alpha = 0.18f) else Color.Transparent,
                        border = if (isTabSelected) {
                            BorderStroke(1.dp, tabAccent.copy(alpha = 0.55f))
                        } else {
                            null
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isPlayingHere) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(tabAccent)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = broadcaster.displayName,
                                color = if (isTabSelected) tabAccent else TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = if (isTabSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Channel chips for selected broadcaster
        val stations = remember(selectedBroadcaster) {
            RadioCatalog.stationsFor(selectedBroadcaster)
        }
        val tabAccent = broadcasterAccent(selectedBroadcaster)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            stations.forEach { station ->
                val isSelected = station.id == activeStation.id
                Surface(
                    onClick = { onSelectStation(station) },
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) tabAccent else BgSurface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) tabAccent else BorderSubtle
                    )
                ) {
                    Text(
                        text = station.shortName,
                        color = if (isSelected) Color(0xFF06131F) else TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OnAirBadge(isPlaying: Boolean) {
    val infiniteTransition = rememberInfiniteTransition(label = "onAirPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (isPlaying) OnAirRed.copy(alpha = 0.18f) else BgSurfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (isPlaying) OnAirRed.copy(alpha = 0.55f) else BorderSubtle
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        if (isPlaying) OnAirRed.copy(alpha = pulseAlpha) else TextMuted
                    )
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isPlaying) "ON AIR" else "LIVE",
                color = if (isPlaying) Color(0xFFFF8FA3) else TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }
    }
}

@Composable
private fun ProgramHeroCard(
    station: RadioStation,
    program: ProgramInfo?,
    nextProgram: ProgramInfo?,
    progress: Float,
    accent: Color,
    isPlaying: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderSubtle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(BgSurfaceElevated)
                    .border(
                        width = 1.dp,
                        color = if (isPlaying) accent.copy(alpha = 0.5f) else BorderSubtle,
                        shape = RoundedCornerShape(18.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (!program?.imageUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = program!!.imageUrl,
                        contentDescription = program.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        loading = { ProgramArtworkPlaceholder(station, accent) },
                        error = { ProgramArtworkPlaceholder(station, accent) }
                    )
                } else {
                    ProgramArtworkPlaceholder(station, accent)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = program?.title ?: "${station.fullName} 생방송",
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(5.dp))

            Text(
                text = program?.formattedTimeRange ?: "${station.frequency} · 편성 정보 불러오는 중",
                color = accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )

            if (program != null) {
                Spacer(modifier = Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = accent,
                    trackColor = BgSurfaceElevated
                )
            }

            if (nextProgram != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "다음 방송",
                        color = TextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${ProgramInfo.formatHhMm(nextProgram.startTime)} ${nextProgram.title}",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgramArtworkPlaceholder(station: RadioStation, accent: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = RadioIcons.Radio,
            contentDescription = null,
            tint = accent.copy(alpha = 0.85f),
            modifier = Modifier.size(50.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = station.fullName,
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = station.frequency,
            color = TextSecondary,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun CurrentSongCard(
    currentSong: CurrentSongInfo?,
    isPlaying: Boolean,
    accent: Color,
    lastUpdatedTime: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (currentSong != null) accent.copy(alpha = 0.16f)
                        else BgSurfaceElevated
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isPlaying && currentSong != null) {
                    MiniEqualizerBars(accent = accent)
                } else {
                    Icon(
                        imageVector = RadioIcons.MusicNote,
                        contentDescription = "선곡 정보",
                        tint = if (currentSong != null) accent else TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = currentSong?.sourceTag?.ifBlank { null } ?: "현재 선곡",
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (lastUpdatedTime.isNotBlank()) {
                        Text(
                            text = "기준 $lastUpdatedTime",
                            color = TextMuted,
                            fontSize = 10.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                if (currentSong != null) {
                    Text(
                        text = currentSong.title,
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (currentSong.artist.isNotBlank()) {
                        Text(
                            text = currentSong.artist,
                            color = TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text(
                        text = "선곡 정보 대기 중 (진행·뉴스 시간)",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun BroadcastInfoCard(
    station: RadioStation,
    program: ProgramInfo?,
    accent: Color,
    lastUpdatedTime: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = RadioIcons.Radio,
                    contentDescription = "방송 안내",
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "방송 정보",
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (lastUpdatedTime.isNotBlank()) {
                        Text(
                            text = "기준 $lastUpdatedTime",
                            color = TextMuted,
                            fontSize = 10.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                val subtitle = program?.subtitle?.takeIf { it.isNotBlank() }
                    ?: "${station.fullName} (${station.frequency}) 실시간 온에어"
                Text(
                    text = subtitle,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MiniEqualizerBars(accent: Color) {
    val transition = rememberInfiniteTransition(label = "eq")
    val bar1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "b1"
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(340), RepeatMode.Reverse),
        label = "b2"
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
        label = "b3"
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.height(18.dp)
    ) {
        listOf(bar1, bar2, bar3).forEach { heightFrac ->
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height((18f * heightFrac).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent)
            )
        }
    }
}

@Composable
private fun PlaybackControlSection(
    status: PlaybackStatus,
    isPlaying: Boolean,
    isLoading: Boolean,
    accent: Color,
    onTogglePlayPause: () -> Unit,
    onReconnectLive: () -> Unit
) {
    val statusLabel = when (status) {
        PlaybackStatus.IDLE -> "재생 버튼을 눌러 생방송 듣기"
        PlaybackStatus.CONNECTING -> "생방송 스트림 연결 중..."
        PlaybackStatus.BUFFERING -> "버퍼링 중..."
        PlaybackStatus.PLAYING -> "실시간 재생 중"
        PlaybackStatus.PAUSED -> "일시정지됨"
        PlaybackStatus.ERROR -> "연결 오류"
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            Spacer(modifier = Modifier.size(48.dp))

            Surface(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                color = if (isPlaying) accent else Color(0xFF2563EB),
                shadowElevation = 10.dp,
                modifier = Modifier.size(76.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = Color.White,
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) RadioIcons.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "일시정지" else "재생",
                            tint = if (isPlaying) Color(0xFF06131F) else Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }

            Surface(
                onClick = onReconnectLive,
                shape = CircleShape,
                color = BgSurfaceElevated,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "생방송 다시 연결",
                        tint = TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = statusLabel,
            color = if (isPlaying) accent else TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun VolumeControlBar(
    volumeFraction: Float,
    accent: Color,
    onVolumeChange: (Float) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { onVolumeChange(if (volumeFraction > 0f) 0f else 0.5f) },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = if (volumeFraction <= 0.01f) RadioIcons.VolumeOff else RadioIcons.VolumeUp,
                    contentDescription = "음량",
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Slider(
                value = volumeFraction.coerceIn(0f, 1f),
                onValueChange = onVolumeChange,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = BgSurfaceElevated
                )
            )

            Text(
                text = "${(volumeFraction * 100).toInt()}%",
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.width(36.dp),
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    accent: Color,
    onRetry: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = OnAirRed.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, OnAirRed.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message,
                color = Color(0xFFFFB4C2),
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRetry) {
                Text(text = "재시도", color = accent, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RecentSongsCard(songs: List<CurrentSongInfo>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderSubtle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = "최근 선곡 기록",
                color = TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))

            songs.take(6).forEachIndexed { idx, song ->
                if (idx > 0) {
                    HorizontalDivider(
                        color = BorderSubtle.copy(alpha = 0.6f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (song.artist.isNotBlank()) {
                            Text(
                                text = song.artist,
                                color = TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (song.regDate.length >= 16) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = song.regDate.substring(11, 16),
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayScheduleSheetContent(
    activeStation: RadioStation,
    activeSchedule: List<ProgramInfo>,
    activeCurrentProgram: ProgramInfo?,
    isPlaying: Boolean,
    onTuneStation: (RadioStation) -> Unit
) {
    var viewedBroadcaster by remember(activeStation.id) { mutableStateOf(activeStation.broadcaster) }
    var viewedStation by remember(activeStation.id) { mutableStateOf(activeStation) }
    var sheetMode by remember { mutableStateOf("schedule") } // "schedule" | "playlist"

    var viewedSchedule by remember(activeStation.id) { mutableStateOf(activeSchedule) }
    var viewedCurrentProgram by remember(activeStation.id) { mutableStateOf(activeCurrentProgram) }
    var isLoadingSchedule by remember { mutableStateOf(false) }

    var viewedPlaylist by remember { mutableStateOf<StationPlaylistSnapshot?>(null) }
    var isLoadingPlaylist by remember { mutableStateOf(false) }

    val viewedAccent = broadcasterAccent(viewedStation.broadcaster)
    val listState = rememberLazyListState()

    LaunchedEffect(viewedStation.id, sheetMode, activeSchedule, activeCurrentProgram) {
        if (sheetMode == "schedule") {
            if (viewedStation.id == activeStation.id && activeSchedule.isNotEmpty()) {
                viewedSchedule = activeSchedule
                viewedCurrentProgram = activeCurrentProgram
                isLoadingSchedule = false
            } else {
                isLoadingSchedule = true
                val result = MbcRadioRepository.fetchOnAirMetadata(
                    station = viewedStation,
                    forceRefreshSchedule = false
                )
                result.onSuccess { snapshot ->
                    viewedSchedule = snapshot.todaySchedule
                    viewedCurrentProgram = snapshot.currentProgram
                }.onFailure {
                    viewedSchedule = emptyList()
                    viewedCurrentProgram = null
                }
                isLoadingSchedule = false
            }
        } else {
            isLoadingPlaylist = true
            viewedPlaylist = null
            val result = MbcRadioRepository.fetchStationPlaylist(
                station = viewedStation,
                forceRefresh = false
            )
            result.onSuccess { snapshot ->
                viewedPlaylist = snapshot
            }.onFailure {
                viewedPlaylist = StationPlaylistSnapshot(
                    stationId = viewedStation.id,
                    programTitle = viewedStation.fullName,
                    dateLabel = "",
                    isRealtime = false,
                    currentSong = null,
                    items = emptyList(),
                    note = "선곡표를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요."
                )
            }
            isLoadingPlaylist = false
        }
    }

    val currentIndex = remember(viewedSchedule, viewedCurrentProgram) {
        if (viewedCurrentProgram == null) -1
        else viewedSchedule.indexOfFirst {
            it.startTime == viewedCurrentProgram!!.startTime &&
                it.title == viewedCurrentProgram!!.title
        }
    }

    LaunchedEffect(viewedStation.id, sheetMode, currentIndex) {
        if (sheetMode == "schedule") {
            if (currentIndex > 1) {
                listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
            } else if (viewedSchedule.isNotEmpty()) {
                listState.scrollToItem(0)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
    ) {
        Text(
            text = viewedStation.fullName,
            color = TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = "${viewedStation.frequency} · 한국 표준시(KST) 기준",
            color = TextMuted,
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.height(12.dp))

        // Independent broadcaster tabs (MBC | KBS | SBS)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = BgMidnight,
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Broadcaster.entries.forEach { broadcaster ->
                    val isTabSelected = broadcaster == viewedBroadcaster
                    val isPlayingHere = activeStation.broadcaster == broadcaster
                    val tabAccent = broadcasterAccent(broadcaster)

                    Surface(
                        onClick = {
                            if (viewedBroadcaster != broadcaster) {
                                viewedBroadcaster = broadcaster
                                viewedStation = if (activeStation.broadcaster == broadcaster) {
                                    activeStation
                                } else {
                                    RadioCatalog.stationsFor(broadcaster).first()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        color = if (isTabSelected) tabAccent.copy(alpha = 0.18f) else Color.Transparent,
                        border = if (isTabSelected) {
                            BorderStroke(1.dp, tabAccent.copy(alpha = 0.55f))
                        } else {
                            null
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 7.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isPlayingHere) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(tabAccent)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                            }
                            Text(
                                text = broadcaster.displayName,
                                color = if (isTabSelected) tabAccent else TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (isTabSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Channel chips for viewed broadcaster
        val tabStations = remember(viewedBroadcaster) {
            RadioCatalog.stationsFor(viewedBroadcaster)
        }
        val tabAccent = broadcasterAccent(viewedBroadcaster)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabStations.forEach { st ->
                val isSelected = st.id == viewedStation.id
                Surface(
                    onClick = { viewedStation = st },
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) tabAccent else BgMidnight,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) tabAccent else BorderSubtle
                    )
                ) {
                    Text(
                        text = st.shortName,
                        color = if (isSelected) Color(0xFF06131F) else TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Tune-in bar when viewing a different station than currently playing
        if (viewedStation.id != activeStation.id) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = BgMidnight,
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${if (isPlaying) "재생 중" else "선택 중"}: ${activeStation.fullName}",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        onClick = { onTuneStation(viewedStation) },
                        shape = RoundedCornerShape(999.dp),
                        color = viewedAccent
                    ) {
                        Text(
                            text = "${viewedStation.shortName} 듣기",
                            color = Color(0xFF06131F),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Mode toggle: 오늘 편성표 | 선곡표 · 현재 곡
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("schedule" to "오늘 편성표", "playlist" to "선곡표 · 현재 곡").forEach { (key, label) ->
                val selected = sheetMode == key
                Surface(
                    onClick = { sheetMode = key },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(11.dp),
                    color = if (selected) viewedAccent.copy(alpha = 0.18f) else BgMidnight,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (selected) viewedAccent.copy(alpha = 0.6f) else BorderSubtle
                    )
                ) {
                    Text(
                        text = label,
                        color = if (selected) viewedAccent else TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (sheetMode == "schedule") {
            if (isLoadingSchedule) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = viewedAccent,
                        strokeWidth = 3.dp
                    )
                }
            } else if (viewedSchedule.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "이 채널의 일간 편성표가 제공되지 않습니다.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.height(360.dp)
                ) {
                    items(viewedSchedule) { item ->
                        val isCurrent = viewedCurrentProgram != null &&
                            item.startTime == viewedCurrentProgram!!.startTime &&
                            item.title == viewedCurrentProgram!!.title

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) viewedAccent.copy(alpha = 0.14f) else BgSurfaceElevated,
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isCurrent) viewedAccent.copy(alpha = 0.6f) else Color.Transparent
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = ProgramInfo.formatHhMm(item.startTime),
                                    color = if (isCurrent) viewedAccent else TextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(50.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.formattedTimeRange,
                                        color = TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                if (isCurrent) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = OnAirRed.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            text = "방송 중",
                                            color = Color(0xFFFF8FA3),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Playlist tab
            if (isLoadingPlaylist) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = viewedAccent,
                        strokeWidth = 3.dp
                    )
                }
            } else {
                val pl = viewedPlaylist
                val uriHandler = LocalUriHandler.current
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = pl?.programTitle ?: viewedStation.fullName,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!pl?.dateLabel.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = pl!!.dateLabel,
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }

                if (!pl?.notice.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = BgMidnight,
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Text(
                            text = pl!!.notice,
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                if (!pl?.sourceUrl.isNullOrBlank()) {
                    Surface(
                        onClick = { runCatching { uriHandler.openUri(pl!!.sourceUrl) } },
                        modifier = Modifier.padding(bottom = 8.dp),
                        shape = RoundedCornerShape(999.dp),
                        color = viewedAccent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, viewedAccent.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "공식 선곡표 원문 보기 ↗",
                            color = viewedAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                val nowSong = pl?.currentSong
                if (nowSong != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = viewedAccent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, viewedAccent.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = OnAirRed.copy(alpha = 0.22f)
                            ) {
                                Text(
                                    text = if (pl.isRealtime) "현재/최근 곡" else "선곡",
                                    color = Color(0xFFFF8FA3),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = nowSong.title,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (nowSong.artist.isNotBlank()) {
                                    Text(
                                        text = nowSong.artist,
                                        color = TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (nowSong.timeLabel.isNotBlank()) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = nowSong.timeLabel,
                                    color = TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                val songs = pl?.items.orEmpty()
                if (songs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = pl?.note?.ifBlank { null } ?: "등록된 선곡표가 없습니다.",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.height(if (nowSong != null) 280.dp else 330.dp)
                    ) {
                        items(songs) { song ->
                            Surface(
                                shape = RoundedCornerShape(13.dp),
                                color = BgSurfaceElevated
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 13.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = song.timeLabel.ifBlank { "#${song.order}" },
                                        color = viewedAccent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.width(44.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = song.title,
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (song.artist.isNotBlank()) {
                                            Text(
                                                text = song.artist,
                                                color = TextSecondary,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
