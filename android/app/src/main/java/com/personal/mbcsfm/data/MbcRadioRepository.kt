package com.personal.mbcsfm.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

object MbcRadioRepository {
    private const val MBC_STREAM_BASE = "https://sminiplay.imbc.com/aacplay.ashx?agent=webapp&channel="
    private const val MBC_SCHEDULE_API = "https://miniapi.imbc.com/Schedule/schedulelist"
    private const val MBC_SONG_API = "https://miniapi.imbc.com/music/somitem"
    private const val MBC_TEMPLATE_BASE = "https://control.imbc.com/Radio/Template/Main?bid="
    private const val MBC_MINIWEB_MUSIC_BASE = "https://miniweb.imbc.com"

    private const val KBS_STREAM_BASE = "https://cfpwwwapi.kbs.co.kr/api/v1/landing/live/channel_code/"
    private const val KBS_WEEKLY_SCHEDULE_BASE = "https://static.api.kbs.co.kr/mediafactory/v1/schedule/weekly"
    private const val KBS_ONAIR_NOW_BASE = "https://static.api.kbs.co.kr/mediafactory/v1/schedule/onair_now"
    private const val KBS_PROGRAM_PAGE_BASE = "https://pprogramapi.kbs.co.kr/api/v1/page"
    private const val KBS_BOARD_LIST_BASE = "https://pbbsapi.kbs.co.kr/board/v1/list"

    private const val SBS_STREAM_BASE = "https://apis.sbs.co.kr/play-api/1.0/livestream/"
    private const val SBS_ONAIR_CHANNEL_BASE = "https://static.apis.sbs.co.kr/play-api/1.0/onair/channel/"
    private const val SBS_SCHEDULE_BASE = "https://static.cloud.sbs.co.kr/schedule/"
    private const val SBS_EMPATHY_BASE = "https://web.gorealra.sbs.co.kr/share/empathylog?c="

    private const val CONNECT_TIMEOUT_MS = 8000
    private const val READ_TIMEOUT_MS = 8000
    private const val CACHE_TTL_MS = 2 * 60 * 60 * 1000L // 2 hours
    private const val LONG_CACHE_TTL_MS = 24 * 60 * 60 * 1000L // 24 hours
    private const val PLAYLIST_CACHE_TTL_MS = 25 * 1000L // 25 seconds

    private val seoulZone: ZoneId = ZoneId.of("Asia/Seoul")
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val yyyymmddFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val isoDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    // SBS schedule paths use non-padded month/day (e.g. 2027/1/2); padded paths return 403
    private val sbsDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/M/d")

    @Volatile
    private var mbcScheduleCache: Map<String, List<ProgramInfo>> = emptyMap()
    @Volatile
    private var mbcScheduleFetchedAtMs: Long = 0L

    private data class CachedSchedule(val programs: List<ProgramInfo>, val fetchedAtMs: Long)
    private data class CachedString(val value: String, val fetchedAtMs: Long)
    private data class MbcProgramPlaylistData(
        val dateIso: String,
        val dateLabel: String,
        val sourceUrl: String,
        val items: List<PlaylistSongItem>
    )
    private data class CachedMbcProgramPlaylist(val data: MbcProgramPlaylistData, val fetchedAtMs: Long)
    private data class CachedSbsEmpathy(
        val programTitle: String,
        val dateLabel: String,
        val items: List<SbsSongEntry>,
        val fetchedAtMs: Long
    )
    private data class SbsSongEntry(
        val id: String,
        val title: String,
        val artist: String,
        val timeLabel: String,
        val regDate: String
    )
    private data class CachedPlaylist(val snapshot: StationPlaylistSnapshot, val fetchedAtMs: Long)

    private val scheduleCache = ConcurrentHashMap<String, CachedSchedule>()
    private val mbcTouchCodeCache = ConcurrentHashMap<String, CachedString>()
    private val mbcProgramPlaylistCache = ConcurrentHashMap<String, CachedMbcProgramPlaylist>()
    private val kbsBbsIdCache = ConcurrentHashMap<String, CachedString>()
    private val sbsEmpathyCache = ConcurrentHashMap<String, CachedSbsEmpathy>()
    private val playlistCache = ConcurrentHashMap<String, CachedPlaylist>()

    suspend fun fetchLiveStreamUrl(station: RadioStation): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val streamUrl = when (station.broadcaster) {
                Broadcaster.MBC -> {
                    httpGet("$MBC_STREAM_BASE${station.streamCode}").trim()
                }
                Broadcaster.KBS -> {
                    val raw = httpGet("$KBS_STREAM_BASE${station.streamCode}")
                    val root = JSONObject(raw)
                    val items = root.optJSONArray("channel_item")
                        ?: root.optJSONObject("channel")?.optJSONArray("item")
                        ?: error("KBS 스트림 정보를 찾을 수 없습니다.")
                    var picked = ""
                    for (i in 0 until items.length()) {
                        val obj = items.optJSONObject(i) ?: continue
                        val url = obj.optString("service_url").trim()
                        val mediaType = obj.optString("media_type").trim()
                        if (url.startsWith("http") && mediaType.equals("radio", ignoreCase = true)) {
                            picked = url
                            break
                        }
                        if (picked.isEmpty() && url.startsWith("http")) {
                            picked = url
                        }
                    }
                    picked
                }
                Broadcaster.SBS -> {
                    httpGet("$SBS_STREAM_BASE${station.streamCode}?protocol=hls&ssl=Y").trim()
                }
            }

            if (!streamUrl.startsWith("http://") && !streamUrl.startsWith("https://")) {
                error("유효한 스트림 주소를 받지 못했습니다.")
            }
            streamUrl
        }
    }

    suspend fun fetchOnAirMetadata(
        station: RadioStation,
        forceRefreshSchedule: Boolean = false
    ): Result<OnAirMetadataSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val nowKst = ZonedDateTime.now(seoulZone)
            when (station.broadcaster) {
                Broadcaster.MBC -> fetchMbcMetadata(station, nowKst, forceRefreshSchedule)
                Broadcaster.KBS -> fetchKbsMetadata(station, nowKst, forceRefreshSchedule)
                Broadcaster.SBS -> fetchSbsMetadata(station, nowKst, forceRefreshSchedule)
            }
        }
    }

    suspend fun fetchStationPlaylist(
        station: RadioStation,
        forceRefresh: Boolean = false
    ): Result<StationPlaylistSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                playlistCache[station.id]?.takeIf { now - it.fetchedAtMs < PLAYLIST_CACHE_TTL_MS }?.let {
                    return@runCatching it.snapshot
                }
            }

            val nowKst = ZonedDateTime.now(seoulZone)
            val meta = when (station.broadcaster) {
                Broadcaster.MBC -> fetchMbcMetadata(station, nowKst, false)
                Broadcaster.KBS -> fetchKbsMetadata(station, nowKst, false)
                Broadcaster.SBS -> fetchSbsMetadata(station, nowKst, false)
            }

            val snapshot = when (station.broadcaster) {
                Broadcaster.SBS -> buildSbsPlaylistSnapshot(station, meta.currentProgram)
                Broadcaster.MBC -> buildMbcPlaylistSnapshot(station, meta.currentProgram, meta.currentSong)
                Broadcaster.KBS -> buildKbsPlaylistSnapshot(station, meta.currentProgram, nowKst)
            }

            playlistCache[station.id] = CachedPlaylist(snapshot, now)
            snapshot
        }
    }

    // region MBC
    private fun fetchMbcMetadata(
        station: RadioStation,
        nowKst: ZonedDateTime,
        forceRefresh: Boolean
    ): OnAirMetadataSnapshot {
        val allByChannel = getMbcScheduleByChannel(forceRefresh)
        val channelWeekly = allByChannel[station.metadataCode.uppercase()].orEmpty()
        val todayKoreanDay = dayOfWeekToKorean(nowKst.dayOfWeek)

        val todayList = channelWeekly
            .filter { it.liveDay == todayKoreanDay }
            .sortedBy { it.startMinutes }

        val nowMinutes = nowKst.hour * 60 + nowKst.minute
        val currentIdx = todayList.indexOfFirst { prog ->
            nowMinutes >= prog.startMinutes && nowMinutes < prog.endMinutes
        }

        val currentProgram = if (currentIdx >= 0) todayList[currentIdx] else null
        val nextProgram = when {
            currentIdx >= 0 && currentIdx + 1 < todayList.size -> todayList[currentIdx + 1]
            currentIdx >= 0 -> {
                val tomorrowDay = dayOfWeekToKorean(nowKst.plusDays(1).dayOfWeek)
                channelWeekly.filter { it.liveDay == tomorrowDay }
                    .minByOrNull { it.startMinutes }
            }
            else -> todayList.firstOrNull { it.startMinutes > nowMinutes }
        }

        val progress = computeProgress(currentProgram, nowMinutes)
        var song = runCatching { fetchMbcCurrentSong(station.metadataCode) }.getOrNull()

        if (song == null && currentProgram != null && currentProgram.broadCastId.isNotBlank()) {
            val todayIso = nowKst.format(isoDateFormatter)
            val mbcPl = runCatching { fetchMbcTodayPlaylistCached(currentProgram.broadCastId) }.getOrNull()
            if (mbcPl != null && mbcPl.dateIso == todayIso && mbcPl.items.isNotEmpty()) {
                val latest = mbcPl.items.first()
                song = CurrentSongInfo(
                    logCd = "mbc_pl_${currentProgram.broadCastId}_${latest.order}",
                    rawText = if (latest.artist.isNotBlank()) "${latest.title} - ${latest.artist}" else latest.title,
                    title = latest.title,
                    artist = latest.artist,
                    regDate = "",
                    sourceTag = "오늘 선곡표 최신곡"
                )
            }
        }

        return OnAirMetadataSnapshot(
            stationId = station.id,
            currentProgram = currentProgram,
            nextProgram = nextProgram,
            todaySchedule = todayList,
            programProgress = progress,
            currentSong = song,
            updatedTimeLabel = nowKst.format(timeFormatter)
        )
    }

    private fun getMbcScheduleByChannel(forceRefresh: Boolean): Map<String, List<ProgramInfo>> {
        val now = System.currentTimeMillis()
        if (!forceRefresh && mbcScheduleCache.isNotEmpty() && now - mbcScheduleFetchedAtMs < CACHE_TTL_MS) {
            return mbcScheduleCache
        }

        val rawJson = httpGet(MBC_SCHEDULE_API)
        val array = JSONArray(rawJson)
        val grouped = HashMap<String, MutableList<ProgramInfo>>()

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val ch = obj.optString("Channel").trim().uppercase()
            if (ch.isEmpty()) continue

            val title = obj.optString("ProgramTitle").trim()
            val startTime = obj.optString("StartTime").trim()
            val endTime = obj.optString("EndTime").trim()
            val liveDay = obj.optString("LiveDays").trim()
            val imageUrl = pickHttpsUrl(
                obj.optString("NewHDPicture"),
                obj.optString("HDPicture"),
                obj.optString("Picture"),
                obj.optString("MiniAppPicture"),
                obj.optString("ThumbnailPicture")
            )
            val runningMinutes = obj.optString("RunningTime").toIntOrNull() ?: 60
            val broadCastId = obj.optString("BroadCastID").trim()

            if (title.isNotEmpty() && startTime.length >= 4 && endTime.length >= 4) {
                grouped.getOrPut(ch) { ArrayList() }.add(
                    ProgramInfo(
                        title = title,
                        startTime = startTime,
                        endTime = endTime,
                        liveDay = liveDay,
                        imageUrl = imageUrl,
                        runningMinutes = runningMinutes,
                        broadCastId = broadCastId
                    )
                )
            }
        }

        if (grouped.isNotEmpty()) {
            mbcScheduleCache = grouped
            mbcScheduleFetchedAtMs = now
        }
        return mbcScheduleCache
    }

    private fun fetchMbcCurrentSong(channelCode: String): CurrentSongInfo? {
        val trimmed = httpGet(MBC_SONG_API).trim()
        if (!trimmed.startsWith("[")) return null

        val array = JSONArray(trimmed)
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (!obj.optString("Channel").equals(channelCode, ignoreCase = true)) continue

            val rawItem = obj.optString("SomItem").trim()
            if (rawItem.isEmpty()) continue

            val cleaned = rawItem.removePrefix("♬").removePrefix("♪").trim()
            val sepIdx = cleaned.indexOf(" - ")
            val title: String
            val artist: String
            if (sepIdx > 0) {
                title = cleaned.substring(0, sepIdx).trim()
                artist = cleaned.substring(sepIdx + 3).trim()
            } else {
                title = cleaned
                artist = ""
            }

            return CurrentSongInfo(
                logCd = obj.optString("LogCD").ifBlank { cleaned },
                rawText = rawItem,
                title = title,
                artist = artist,
                regDate = obj.optString("RegDate").trim()
            )
        }
        return null
    }

    private fun getMbcTouchCode(broadCastId: String): String {
        if (broadCastId.isBlank()) return ""
        val now = System.currentTimeMillis()
        mbcTouchCodeCache[broadCastId]?.takeIf { now - it.fetchedAtMs < LONG_CACHE_TTL_MS }?.let {
            return it.value
        }
        val raw = httpGet("$MBC_TEMPLATE_BASE${urlEncode(broadCastId)}")
        val obj = JSONObject(raw)
        val code = obj.optString("TouchCode").ifBlank { obj.optString("touchCode") }.trim()
        mbcTouchCodeCache[broadCastId] = CachedString(code, now)
        return code
    }

    private fun fetchMbcTodayPlaylistCached(broadCastId: String): MbcProgramPlaylistData? {
        if (broadCastId.isBlank()) return null
        val now = System.currentTimeMillis()
        mbcProgramPlaylistCache[broadCastId]?.takeIf { now - it.fetchedAtMs < 60 * 1000L }?.let {
            return it.data
        }

        val touchCode = getMbcTouchCode(broadCastId)
        if (touchCode.isBlank()) return null

        val listHtml = httpGet("$MBC_MINIWEB_MUSIC_BASE/Music?page=1&progCode=${urlEncode(touchCode)}")
        val rowRegex = Regex(
            """<tr[^>]*>\s*<td[^>]*>\s*(\d{4}-\d{2}-\d{2})\s*</td>\s*<td[^>]*>\s*<a[^>]*href=['"](/Music/View\?seqID=\d+&(?:amp;)?progCode=[^'"]+)['"][\s\S]*?<p[^>]*class=['"][^'"]*title[^'"]*['"][^>]*>([\s\S]*?)</p>""",
            RegexOption.IGNORE_CASE
        )
        val linkRegex = Regex(
            """href=['"](/Music/View\?seqID=\d+&(?:amp;)?progCode=[^'"]+)['"][\s\S]*?<p[^>]*class=['"][^'"]*title[^'"]*['"][^>]*>([\s\S]*?)</p>""",
            RegexOption.IGNORE_CASE
        )
        val rowMatch = rowRegex.find(listHtml)
        val fallbackMatch = if (rowMatch == null) linkRegex.find(listHtml) else null
        if (rowMatch == null && fallbackMatch == null) return null

        val dateIso = rowMatch?.groupValues?.get(1).orEmpty()
        val viewPath = (rowMatch?.groupValues?.get(2) ?: fallbackMatch!!.groupValues[1])
            .replace("&amp;", "&")
        val dateLabel = decodeHtmlEntities(
            stripHtmlTags(rowMatch?.groupValues?.get(3) ?: fallbackMatch!!.groupValues[2])
        )

        val viewHtml = httpGet("$MBC_MINIWEB_MUSIC_BASE$viewPath")
        val items = ArrayList<PlaylistSongItem>()
        val tbody = Regex("""<tbody[^>]*>([\s\S]*?)</tbody>""", RegexOption.IGNORE_CASE)
            .find(viewHtml)?.groupValues?.get(1)
        if (tbody != null) {
            val trRegex = Regex("""<tr[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
            val numRegex = Regex("""<td[^>]*>\s*(\d+)\s*</td>""", RegexOption.IGNORE_CASE)
            val titleRegex = Regex("""<p[^>]*class=['"][^'"]*title[^'"]*['"][^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
            val singerRegex = Regex("""<p[^>]*class=['"][^'"]*singer[^'"]*['"][^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)

            for (trMatch in trRegex.findAll(tbody)) {
                val row = trMatch.groupValues[1]
                val num = numRegex.find(row)?.groupValues?.get(1)?.toIntOrNull()
                val title = titleRegex.find(row)?.groupValues?.get(1)
                    ?.let { decodeHtmlEntities(stripHtmlTags(it)) }.orEmpty()
                val artist = singerRegex.find(row)?.groupValues?.get(1)
                    ?.let { decodeHtmlEntities(stripHtmlTags(it)) }.orEmpty()
                if (title.isNotBlank()) {
                    val orderNum = num ?: (items.size + 1)
                    items.add(
                        PlaylistSongItem(
                            order = orderNum,
                            title = title,
                            artist = artist,
                            timeLabel = "#$orderNum"
                        )
                    )
                }
            }
        }

        val data = MbcProgramPlaylistData(
            dateIso = dateIso,
            dateLabel = dateLabel,
            sourceUrl = "$MBC_MINIWEB_MUSIC_BASE$viewPath",
            items = items.reversed()
        )
        mbcProgramPlaylistCache[broadCastId] = CachedMbcProgramPlaylist(data, now)
        return data
    }

    private fun buildMbcPlaylistSnapshot(
        station: RadioStation,
        currentProgram: ProgramInfo?,
        currentSong: CurrentSongInfo?
    ): StationPlaylistSnapshot {
        val bid = currentProgram?.broadCastId.orEmpty()
        val mbcPl = if (bid.isNotBlank()) {
            runCatching { fetchMbcTodayPlaylistCached(bid) }.getOrNull()
        } else {
            null
        }
        val items = mbcPl?.items.orEmpty()

        val nowSong = currentSong?.let {
            val t = if (it.regDate.length >= 16) {
                it.regDate.substring(11, 16)
            } else {
                it.sourceTag
            }
            PlaylistSongItem(order = 0, title = it.title, artist = it.artist, timeLabel = t)
        }

        val note = if (items.isEmpty() && nowSong == null) {
            "뉴스·시사 프로그램이거나 아직 선곡표가 등록되지 않았습니다."
        } else {
            ""
        }

        return StationPlaylistSnapshot(
            stationId = station.id,
            programTitle = currentProgram?.title ?: station.fullName,
            dateLabel = mbcPl?.dateLabel?.ifBlank { null } ?: "실시간 선곡",
            isRealtime = currentSong != null && currentSong.sourceTag.isBlank(),
            currentSong = nowSong,
            items = items,
            note = note,
            notice = "",
            sourceUrl = mbcPl?.sourceUrl.orEmpty()
        )
    }
    // endregion

    // region KBS
    private fun fetchKbsMetadata(
        station: RadioStation,
        nowKst: ZonedDateTime,
        forceRefresh: Boolean
    ): OnAirMetadataSnapshot {
        // KBS broadcast day runs from 05:00 to 29:00 (next day 05:00)
        val broadcastDate = if (nowKst.hour < 5) nowKst.minusDays(1) else nowKst
        val dateStr = broadcastDate.format(yyyymmddFormatter)
        val nowBroadcastMinutes = if (nowKst.hour < 5) {
            (nowKst.hour + 24) * 60 + nowKst.minute
        } else {
            nowKst.hour * 60 + nowKst.minute
        }

        val todayList = getKbsDailySchedule(station.metadataCode, dateStr, forceRefresh)
        val currentIdx = todayList.indexOfFirst { prog ->
            nowBroadcastMinutes >= prog.startMinutes && nowBroadcastMinutes < prog.endMinutes
        }

        var currentProgram = if (currentIdx >= 0) todayList[currentIdx] else null
        val nextProgram = when {
            currentIdx >= 0 && currentIdx + 1 < todayList.size -> todayList[currentIdx + 1]
            else -> todayList.firstOrNull { it.startMinutes > nowBroadcastMinutes }
        }

        if (currentProgram == null) {
            currentProgram = runCatching { fetchKbsOnAirNow(station.metadataCode) }.getOrNull()
        }

        val progress = computeProgress(currentProgram, nowBroadcastMinutes)

        return OnAirMetadataSnapshot(
            stationId = station.id,
            currentProgram = currentProgram,
            nextProgram = nextProgram,
            todaySchedule = todayList,
            programProgress = progress,
            currentSong = null,
            updatedTimeLabel = nowKst.format(timeFormatter)
        )
    }

    private fun getKbsDailySchedule(
        channelCode: String,
        dateStr: String,
        forceRefresh: Boolean
    ): List<ProgramInfo> {
        val cacheKey = "kbs_${channelCode}_$dateStr"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            scheduleCache[cacheKey]?.takeIf { now - it.fetchedAtMs < CACHE_TTL_MS }?.let {
                return it.programs
            }
        }

        val url = "$KBS_WEEKLY_SCHEDULE_BASE?rtype=json&channel_code=$channelCode" +
            "&program_planned_date_from=$dateStr&program_planned_date_to=$dateStr&local_station_code=00"
        val raw = httpGet(url).trim()
        if (!raw.startsWith("[")) return emptyList()

        val rootArr = JSONArray(raw)
        val result = ArrayList<ProgramInfo>()
        for (i in 0 until rootArr.length()) {
            val dayObj = rootArr.optJSONObject(i) ?: continue
            val schedules = dayObj.optJSONArray("schedules") ?: continue
            for (j in 0 until schedules.length()) {
                val item = schedules.optJSONObject(j) ?: continue
                val title = item.optString("program_title")
                    .ifBlank { item.optString("programming_table_title") }
                    .trim()
                val startRaw = item.optString("program_planned_start_time").trim()
                val endRaw = item.optString("program_planned_end_time").trim()
                if (title.isEmpty() || startRaw.length < 4 || endRaw.length < 4) continue

                val startHhMm = startRaw.substring(0, 4)
                val endHhMm = endRaw.substring(0, 4)
                val duration = item.optString("program_planned_duration_m").toIntOrNull() ?: 60
                val img = pickHttpsUrl(item.optString("image_w"))
                val actor = item.optString("program_actor").trim()
                val subtitle = item.optString("program_subtitle").trim()
                    .ifBlank { if (actor.isNotBlank()) "진행: $actor" else "" }

                result.add(
                    ProgramInfo(
                        title = title,
                        startTime = startHhMm,
                        endTime = endHhMm,
                        imageUrl = img,
                        runningMinutes = duration,
                        subtitle = subtitle,
                        kbsSource = item.optString("source").trim(),
                        kbsSname = item.optString("sname").trim(),
                        kbsStype = item.optString("stype").trim()
                    )
                )
            }
        }

        val sorted = result.sortedBy { it.startMinutes }
        if (sorted.isNotEmpty()) {
            scheduleCache[cacheKey] = CachedSchedule(sorted, now)
        }
        return sorted
    }

    private fun fetchKbsOnAirNow(channelCode: String): ProgramInfo? {
        val url = "$KBS_ONAIR_NOW_BASE?channel_code=$channelCode&local_station_code=00"
        val raw = httpGet(url).trim()
        if (!raw.startsWith("[")) return null
        val arr = JSONArray(raw)
        val chObj = arr.optJSONObject(0) ?: return null
        val schedules = chObj.optJSONArray("schedules") ?: return null
        val item = schedules.optJSONObject(0) ?: return null
        val title = item.optString("program_title").trim()
        val startRaw = item.optString("program_planned_start_time").trim()
        val endRaw = item.optString("program_planned_end_time").trim()
        if (title.isEmpty() || startRaw.length < 4 || endRaw.length < 4) return null

        return ProgramInfo(
            title = title,
            startTime = startRaw.substring(0, 4),
            endTime = endRaw.substring(0, 4),
            imageUrl = pickHttpsUrl(item.optString("image_w")),
            runningMinutes = item.optString("program_planned_duration_m").toIntOrNull() ?: 60,
            subtitle = item.optString("program_actor").trim().let { if (it.isNotBlank()) "진행: $it" else "" },
            kbsSource = item.optString("source").trim(),
            kbsSname = item.optString("sname").trim(),
            kbsStype = item.optString("stype").trim()
        )
    }

    private fun getKbsPlaylistBbsId(source: String, sname: String, stype: String): String {
        if (source.isBlank() || sname.isBlank() || stype.isBlank()) return ""
        val key = "$source/$sname/$stype"
        val now = System.currentTimeMillis()
        kbsBbsIdCache[key]?.takeIf { now - it.fetchedAtMs < LONG_CACHE_TTL_MS }?.let {
            return it.value
        }

        val url = "$KBS_PROGRAM_PAGE_BASE?platform=M&source=${urlEncode(source)}" +
            "&sname=${urlEncode(sname)}&stype=${urlEncode(stype)}&page_type=index"
        val raw = httpGet(url)
        val page = JSONObject(raw)
        val menus = page.optJSONObject("data")?.optJSONArray("program_menu") ?: JSONArray()
        var bbsId = ""
        val bbsRegex = Regex("""bbs_loc=([^,&]+)""")

        for (i in 0 until menus.length()) {
            val menu = menus.optJSONObject(i) ?: continue
            val candidates = ArrayList<JSONObject>()
            candidates.add(menu)
            val subitems = menu.optJSONArray("subitems")
            if (subitems != null) {
                for (j in 0 until subitems.length()) {
                    subitems.optJSONObject(j)?.let { candidates.add(it) }
                }
            }
            for (cand in candidates) {
                val t = cand.optString("title")
                val u = cand.optString("url")
                if (t.contains("선곡")) {
                    val m = bbsRegex.find(u)
                    if (m != null) {
                        bbsId = m.groupValues[1]
                        break
                    }
                }
            }
            if (bbsId.isNotEmpty()) break
        }

        kbsBbsIdCache[key] = CachedString(bbsId, now)
        return bbsId
    }

    private fun isKbsNoiseLine(line: String): Boolean {
        val s = line.trim()
        if (s.length < 2) return true
        val punctOnly = Regex("""^[\s><\-_=*•·~!?.,:;'"()\[\]{}💛💙❤️💚💜🧡🤍🖤🎵🎶♪♬★☆■◆▶◀●○]+$""")
        if (punctOnly.matches(s)) return true
        val strippedDecor = s
            .replace(Regex("""^[^가-힣A-Za-z0-9]+"""), "")
            .replace(Regex("""[^가-힣A-Za-z0-9]+$"""), "")
            .trim()
        val partHeader = Regex("""^(?:\d+(?:\s*[,·~&]\s*\d+)*\s*부|오프닝|클로징|코너|신청곡|선곡표)$""")
        return partHeader.matches(strippedDecor)
    }

    private fun parseKbsPlaylistPost(postContents: String): List<PlaylistSongItem> {
        val unescaped = decodeHtmlEntities(postContents)
        val withNewlines = Regex("""<(?:br\s*/?|/p|/div|/tr|/li)>""", RegexOption.IGNORE_CASE)
            .replace(unescaped, "\n")
        val stripped = stripHtmlTags(withNewlines)
        val lines = stripped.lines()
            .map { it.replace(Regex("""\s+"""), " ").trim() }
            .filter { it.isNotEmpty() }

        val stopRegex = Regex("""선물\s*당첨|당첨자|선물방|모바일\s*쿠폰|\[일반사연\]|청취자\s*선물|상품\s*안내""")
        val standaloneNumRegex = Regex("""^\d+\.$""")

        // Mode A: Numbered multi-line classic/gugak style ("1." on its own line, followed by title & "/ performer")
        val standaloneNumIndices = ArrayList<Int>()
        for (i in lines.indices) {
            if (stopRegex.containsMatchIn(lines[i])) break
            if (standaloneNumRegex.matches(lines[i])) {
                standaloneNumIndices.add(i)
            }
        }

        if (standaloneNumIndices.size >= 2) {
            val items = ArrayList<PlaylistSongItem>()
            for (k in standaloneNumIndices.indices) {
                val startIdx = standaloneNumIndices[k] + 1
                val endIdx = if (k + 1 < standaloneNumIndices.size) standaloneNumIndices[k + 1] else lines.size
                val block = ArrayList<String>()
                for (j in startIdx until endIdx) {
                    if (stopRegex.containsMatchIn(lines[j])) break
                    if (!isKbsNoiseLine(lines[j])) block.add(lines[j])
                }
                if (block.isEmpty()) continue
                val titleLine = block[0].replace(Regex("""^/\s*"""), "").trim()
                val performerLine = block.drop(1).firstOrNull { it.startsWith("/") }.orEmpty()
                val artist = performerLine.replace(Regex("""^/\s*"""), "").trim()
                if (titleLine.isNotEmpty()) {
                    val idx = items.size + 1
                    items.add(PlaylistSongItem(order = idx, title = titleLine, artist = artist, timeLabel = "#$idx"))
                }
                if (items.size >= 40) break
            }
            if (items.isNotEmpty()) return items
        }

        // Mode B: Standard pop/radio format ("곡명 / 가수", "가수 / 곡명", "곡명 - 가수")
        val leadNumRegex = Regex("""^\d+[.)]\s*""")
        val items = ArrayList<PlaylistSongItem>()
        for (line in lines) {
            if (stopRegex.containsMatchIn(line)) break
            if (isKbsNoiseLine(line)) continue
            if (line.length > 140) continue

            val clean = leadNumRegex.replace(line, "").trim()
            if (isKbsNoiseLine(clean)) continue

            val wideSlash = clean.indexOf(" / ")
            val tightSlash = if (wideSlash >= 0) wideSlash else clean.indexOf('/')
            val dashIdx = clean.indexOf(" - ")

            var title = ""
            var artist = ""
            if (tightSlash > 0 && tightSlash < clean.length - 1) {
                val left = clean.substring(0, tightSlash).trim()
                val right = clean.substring(tightSlash + if (wideSlash >= 0) 3 else 1).trim()
                if (left.isNotEmpty() && right.isNotEmpty()) {
                    title = left
                    artist = right
                }
            } else if (dashIdx > 0 && dashIdx < clean.length - 3) {
                val left = clean.substring(0, dashIdx).trim()
                val right = clean.substring(dashIdx + 3).trim()
                if (left.isNotEmpty() && right.isNotEmpty()) {
                    title = left
                    artist = right
                }
            }

            if (title.isNotEmpty()) {
                val idx = items.size + 1
                items.add(PlaylistSongItem(order = idx, title = title, artist = artist, timeLabel = "#$idx"))
            }
            if (items.size >= 40) break
        }
        return items
    }

    private fun buildKbsPlaylistSnapshot(
        station: RadioStation,
        currentProgram: ProgramInfo?,
        nowKst: ZonedDateTime
    ): StationPlaylistSnapshot {
        var dateLabel = ""
        var sourceUrl = ""
        var isTodayPost = false
        var items: List<PlaylistSongItem> = emptyList()

        if (currentProgram != null &&
            currentProgram.kbsSource.isNotBlank() &&
            currentProgram.kbsSname.isNotBlank() &&
            currentProgram.kbsStype.isNotBlank()
        ) {
            runCatching {
                val bbsId = getKbsPlaylistBbsId(
                    currentProgram.kbsSource,
                    currentProgram.kbsSname,
                    currentProgram.kbsStype
                )
                if (bbsId.isNotBlank()) {
                    val raw = httpGet("$KBS_BOARD_LIST_BASE?bbs_id=${urlEncode(bbsId)}&page=1&page_size=6")
                    val root = JSONObject(raw)
                    val postsArr = root.optJSONArray("data") ?: JSONArray()
                    val allPosts = ArrayList<JSONObject>()
                    for (i in 0 until postsArr.length()) {
                        postsArr.optJSONObject(i)?.let { allPosts.add(it) }
                    }
                    val regular = allPosts.filter { it.optInt("notice_order", 0) == 0 }
                    val pool = if (regular.isNotEmpty()) regular else allPosts

                    val mm = "%02d".format(nowKst.monthValue)
                    val dd = "%02d".format(nowKst.dayOfMonth)
                    val todayPatterns = listOf(
                        "${nowKst.monthValue}월 ${nowKst.dayOfMonth}일",
                        "${nowKst.monthValue}월${nowKst.dayOfMonth}일",
                        "$mm.$dd",
                        "${nowKst.year}-$mm-$dd"
                    )
                    val todayMatch = pool.firstOrNull { post ->
                        val t = decodeHtmlEntities(post.optString("post_title"))
                        todayPatterns.any { pat -> t.contains(pat) }
                    }
                    isTodayPost = todayMatch != null
                    val picked = todayMatch ?: pool.firstOrNull()

                    if (picked != null) {
                        dateLabel = decodeHtmlEntities(picked.optString("post_title")).trim()
                        sourceUrl = pickHttpsUrl(picked.optString("link_url"), root.optString("link_url"))
                        items = parseKbsPlaylistPost(picked.optString("post_contents"))
                    }
                }
            }
        }

        val notice = if (items.isNotEmpty()) {
            if (isTodayPost) {
                "KBS는 실시간 곡 API가 없어 공식 선곡표 게시판 기준 목록을 표시합니다."
            } else {
                "KBS는 실시간 선곡 미제공 · 가장 최근 게시된 [$dateLabel] 선곡표입니다."
            }
        } else {
            ""
        }

        val note = if (items.isEmpty()) {
            "시사·토크 프로그램이거나 KBS 공식 게시판에 아직 선곡표가 등록되지 않았습니다."
        } else {
            ""
        }

        return StationPlaylistSnapshot(
            stationId = station.id,
            programTitle = currentProgram?.title ?: station.fullName,
            dateLabel = dateLabel.ifBlank { "프로그램 선곡표" },
            isRealtime = false,
            currentSong = null,
            items = items,
            note = note,
            notice = notice,
            sourceUrl = sourceUrl
        )
    }
    // endregion

    // region SBS
    private fun fetchSbsEmpathyPlaylist(empathyCode: String): CachedSbsEmpathy? {
        if (empathyCode.isBlank()) return null
        val now = System.currentTimeMillis()
        sbsEmpathyCache[empathyCode]?.takeIf { now - it.fetchedAtMs < PLAYLIST_CACHE_TTL_MS }?.let {
            return it
        }

        val html = httpGet("$SBS_EMPATHY_BASE${urlEncode(empathyCode)}")
        val match = Regex("""<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)</script>""").find(html)
            ?: return null
        val nextData = JSONObject(match.groupValues[1])
        val interactionData = nextData.optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONObject("interactionData")
            ?: return null

        val onair = interactionData.optJSONObject("onair")
        val rawList = interactionData.optJSONArray("playlist") ?: JSONArray()
        val entries = ArrayList<SbsSongEntry>(rawList.length())

        for (i in 0 until rawList.length()) {
            val item = rawList.optJSONObject(i) ?: continue
            val songTitle = item.optString("SONG_TITLE").trim()
            if (songTitle.isEmpty() || item.optString("DISPLAY_YN") == "N") continue

            val artist = item.optString("DISPLAY_NAME").ifBlank { item.optString("ARTIST_NAME") }.trim()
            val startRaw = item.optString("START_TIME").ifBlank { item.optString("REG_DATE") }
                .replace(Regex("""\D"""), "")
            val timeLabel = if (startRaw.length >= 12) {
                "${startRaw.substring(8, 10)}:${startRaw.substring(10, 12)}"
            } else {
                ""
            }
            val regDate = if (startRaw.length >= 12) {
                "${startRaw.substring(0, 4)}-${startRaw.substring(4, 6)}-${startRaw.substring(6, 8)} $timeLabel"
            } else {
                ""
            }
            entries.add(
                SbsSongEntry(
                    id = item.optString("SBS_SEQ").ifBlank { item.optString("_id") }.ifBlank { songTitle },
                    title = songTitle,
                    artist = artist,
                    timeLabel = timeLabel,
                    regDate = regDate
                )
            )
        }

        val realDate = onair?.optString("real_date").orEmpty()
        val dateLabel = if (realDate.length >= 8) {
            "${realDate.substring(0, 4)}-${realDate.substring(4, 6)}-${realDate.substring(6, 8)} 실시간"
        } else {
            "실시간 선곡표"
        }

        val cached = CachedSbsEmpathy(
            programTitle = onair?.optString("title").orEmpty().trim(),
            dateLabel = dateLabel,
            items = entries.reversed(),
            fetchedAtMs = now
        )
        sbsEmpathyCache[empathyCode] = cached
        return cached
    }

    private fun buildSbsPlaylistSnapshot(
        station: RadioStation,
        currentProgram: ProgramInfo?
    ): StationPlaylistSnapshot {
        val sbsPl = runCatching { fetchSbsEmpathyPlaylist(station.empathyCode) }.getOrNull()
        val rawItems = sbsPl?.items.orEmpty()
        val items = rawItems.mapIndexed { idx, s ->
            PlaylistSongItem(
                order = rawItems.size - idx,
                title = s.title,
                artist = s.artist,
                timeLabel = s.timeLabel.ifBlank { "#${rawItems.size - idx}" }
            )
        }
        val latest = items.firstOrNull()
        return StationPlaylistSnapshot(
            stationId = station.id,
            programTitle = sbsPl?.programTitle?.ifBlank { null } ?: currentProgram?.title ?: station.fullName,
            dateLabel = sbsPl?.dateLabel ?: "실시간 선곡표",
            isRealtime = true,
            currentSong = latest,
            items = items,
            note = if (items.isEmpty()) "현재 등록된 선곡이 없습니다." else ""
        )
    }

    private fun fetchSbsMetadata(
        station: RadioStation,
        nowKst: ZonedDateTime,
        forceRefresh: Boolean
    ): OnAirMetadataSnapshot {
        val scheduleDate = if (nowKst.hour < 1) nowKst.minusDays(1) else nowKst
        val datePath = scheduleDate.format(sbsDateFormatter)
        val nowBroadcastMinutes = if (nowKst.hour < 1) {
            (nowKst.hour + 24) * 60 + nowKst.minute
        } else {
            nowKst.hour * 60 + nowKst.minute
        }

        val todayList = if (station.scheduleCode.isNotBlank()) {
            runCatching {
                getSbsDailySchedule(station.scheduleCode, datePath, forceRefresh)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val onAirInfo = runCatching { fetchSbsOnAirChannel(station.metadataCode) }.getOrNull()

        val currentSong = runCatching {
            fetchSbsEmpathyPlaylist(station.empathyCode)?.items?.firstOrNull()?.let { latest ->
                CurrentSongInfo(
                    logCd = latest.id,
                    rawText = if (latest.artist.isNotBlank()) "${latest.title} - ${latest.artist}" else latest.title,
                    title = latest.title,
                    artist = latest.artist,
                    regDate = latest.regDate
                )
            }
        }.getOrNull()

        val currentIdx = todayList.indexOfFirst { prog ->
            nowBroadcastMinutes >= prog.startMinutes && nowBroadcastMinutes < prog.endMinutes
        }

        val scheduleCurrent = if (currentIdx >= 0) todayList[currentIdx] else null
        val currentProgram = when {
            onAirInfo != null && scheduleCurrent != null -> {
                onAirInfo.copy(
                    imageUrl = onAirInfo.imageUrl.ifBlank { scheduleCurrent.imageUrl }
                )
            }
            onAirInfo != null -> onAirInfo
            else -> scheduleCurrent
        }

        val nextProgram = when {
            currentIdx >= 0 && currentIdx + 1 < todayList.size -> todayList[currentIdx + 1]
            else -> todayList.firstOrNull { it.startMinutes > nowBroadcastMinutes }
        }

        val progress = computeProgress(currentProgram, nowBroadcastMinutes)

        return OnAirMetadataSnapshot(
            stationId = station.id,
            currentProgram = currentProgram,
            nextProgram = nextProgram,
            todaySchedule = todayList,
            programProgress = progress,
            currentSong = currentSong,
            updatedTimeLabel = nowKst.format(timeFormatter)
        )
    }

    private fun fetchSbsOnAirChannel(channelId: String): ProgramInfo? {
        val raw = httpGet("$SBS_ONAIR_CHANNEL_BASE$channelId")
        val info = JSONObject(raw)
            .optJSONObject("onair")
            ?.optJSONObject("info")
            ?: return null

        val title = info.optString("title").trim()
        if (title.isEmpty()) return null

        val start = info.optString("starttime").replace(":", "").trim().ifBlank { "0000" }
        val end = info.optString("endtime").replace(":", "").trim().ifBlank { "2400" }
        val thumbs = info.optJSONObject("thumbs")
        val imageUrl = pickHttpsUrl(
            thumbs?.optString("640").orEmpty(),
            info.optString("program_image"),
            info.optString("thumbimg")
        )

        return ProgramInfo(
            title = title,
            startTime = start,
            endTime = end,
            imageUrl = imageUrl,
            subtitle = info.optString("guest_name").trim()
        )
    }

    private fun getSbsDailySchedule(
        scheduleCode: String,
        datePath: String,
        forceRefresh: Boolean
    ): List<ProgramInfo> {
        val cacheKey = "sbs_${scheduleCode}_$datePath"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            scheduleCache[cacheKey]?.takeIf { now - it.fetchedAtMs < CACHE_TTL_MS }?.let {
                return it.programs
            }
        }

        val raw = httpGet("$SBS_SCHEDULE_BASE$datePath/$scheduleCode.json").trim()
        if (!raw.startsWith("[")) return emptyList()

        val arr = JSONArray(raw)
        val result = ArrayList<ProgramInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val start = obj.optString("start_time").replace(":", "").trim()
            val end = obj.optString("end_time").replace(":", "").trim()
            if (title.isEmpty() || start.length < 4 || end.length < 4) continue

            val img = pickHttpsUrl(
                obj.optString("program_image"),
                obj.optString("circle_image")
            )
            result.add(
                ProgramInfo(
                    title = title,
                    startTime = start,
                    endTime = end,
                    imageUrl = img
                )
            )
        }

        val sorted = result.sortedBy { it.startMinutes }
        if (sorted.isNotEmpty()) {
            scheduleCache[cacheKey] = CachedSchedule(sorted, now)
        }
        return sorted
    }
    // endregion

    private fun computeProgress(program: ProgramInfo?, nowMinutes: Int): Float {
        if (program == null) return 0f
        val start = program.startMinutes
        val end = program.endMinutes
        val duration = (end - start).coerceAtLeast(1)
        val adjustedNow = if (nowMinutes < start && end > 24 * 60) nowMinutes + 24 * 60 else nowMinutes
        return ((adjustedNow - start).toFloat() / duration).coerceIn(0f, 1f)
    }

    private fun pickHttpsUrl(vararg candidates: String): String {
        return candidates
            .firstOrNull { it.startsWith("https://") || it.startsWith("http://") }
            ?.replace("http://", "https://")
            .orEmpty()
    }

    private fun stripHtmlTags(raw: String): String =
        Regex("""<[^>]+>""").replace(raw, " ")

    private fun decodeHtmlEntities(raw: String): String {
        var s = raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
        s = Regex("""&#(\d+);""").replace(s) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null) code.toChar().toString() else m.value
        }
        return s.trim()
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun httpGet(urlString: String): String {
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) KoreaRadio/1.3")
            setRequestProperty("Accept", "application/json, text/plain, */*")
            instanceFollowRedirects = true
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                error("HTTP $code")
            }
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                return reader.readText()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun dayOfWeekToKorean(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "월"
        DayOfWeek.TUESDAY -> "화"
        DayOfWeek.WEDNESDAY -> "수"
        DayOfWeek.THURSDAY -> "목"
        DayOfWeek.FRIDAY -> "금"
        DayOfWeek.SATURDAY -> "토"
        DayOfWeek.SUNDAY -> "일"
    }
}

data class OnAirMetadataSnapshot(
    val stationId: String,
    val currentProgram: ProgramInfo?,
    val nextProgram: ProgramInfo?,
    val todaySchedule: List<ProgramInfo>,
    val programProgress: Float,
    val currentSong: CurrentSongInfo?,
    val updatedTimeLabel: String
)
