'use strict';

const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const { URL } = require('node:url');

const PORT = Number(process.env.PORT) || 8080;
const HOST = process.env.K_SERVICE ? '0.0.0.0' : '127.0.0.1';
const PUBLIC_DIR = path.join(__dirname, 'public');

const STATIONS = [
  // MBC (3)
  {
    id: 'mbc_sfm',
    broadcaster: 'MBC',
    shortName: '표준FM',
    fullName: 'MBC 표준FM',
    frequency: '95.9 MHz',
    streamCode: 'sfm',
    metadataCode: 'STFM',
    scheduleCode: '',
    supportsSongApi: true,
    accent: '#38BDF8',
  },
  {
    id: 'mbc_mfm',
    broadcaster: 'MBC',
    shortName: 'FM4U',
    fullName: 'MBC FM4U',
    frequency: '91.9 MHz',
    streamCode: 'mfm',
    metadataCode: 'FM4U',
    scheduleCode: '',
    supportsSongApi: true,
    accent: '#38BDF8',
  },
  {
    id: 'mbc_chm',
    broadcaster: 'MBC',
    shortName: '올댓뮤직',
    fullName: 'MBC 올댓뮤직',
    frequency: '디지털 채널',
    streamCode: 'chm',
    metadataCode: 'CHAM',
    scheduleCode: '',
    supportsSongApi: true,
    accent: '#38BDF8',
  },
  // KBS (6)
  {
    id: 'kbs_21',
    broadcaster: 'KBS',
    shortName: '1라디오',
    fullName: 'KBS 1라디오',
    frequency: '97.3 MHz',
    streamCode: '21',
    metadataCode: '21',
    scheduleCode: '',
    supportsSongApi: false,
    accent: '#60A5FA',
  },
  {
    id: 'kbs_22',
    broadcaster: 'KBS',
    shortName: '해피FM',
    fullName: 'KBS 2라디오 해피FM',
    frequency: '106.1 MHz',
    streamCode: '22',
    metadataCode: '22',
    scheduleCode: '',
    supportsSongApi: false,
    accent: '#60A5FA',
  },
  {
    id: 'kbs_23',
    broadcaster: 'KBS',
    shortName: '3라디오',
    fullName: 'KBS 3라디오 사랑의 소리',
    frequency: '104.9 MHz',
    streamCode: '23',
    metadataCode: '23',
    scheduleCode: '',
    supportsSongApi: false,
    accent: '#60A5FA',
  },
  {
    id: 'kbs_24',
    broadcaster: 'KBS',
    shortName: '클래식FM',
    fullName: 'KBS 1FM 클래식FM',
    frequency: '93.1 MHz',
    streamCode: '24',
    metadataCode: '24',
    scheduleCode: '',
    supportsSongApi: false,
    accent: '#60A5FA',
  },
  {
    id: 'kbs_25',
    broadcaster: 'KBS',
    shortName: '쿨FM',
    fullName: 'KBS 2FM 쿨FM',
    frequency: '89.1 MHz',
    streamCode: '25',
    metadataCode: '25',
    scheduleCode: '',
    supportsSongApi: false,
    accent: '#60A5FA',
  },
  {
    id: 'kbs_26',
    broadcaster: 'KBS',
    shortName: '한민족방송',
    fullName: 'KBS 한민족방송',
    frequency: 'AM 972 kHz',
    streamCode: '26',
    metadataCode: '26',
    scheduleCode: '',
    supportsSongApi: false,
    accent: '#60A5FA',
  },
  // SBS (3)
  {
    id: 'sbs_powerfm',
    broadcaster: 'SBS',
    shortName: '파워FM',
    fullName: 'SBS 파워FM',
    frequency: '107.7 MHz',
    streamCode: 'powerpc/powerfm',
    metadataCode: 'S07',
    scheduleCode: 'Power',
    empathyCode: 'powerfm',
    supportsSongApi: true,
    accent: '#2DD4BF',
  },
  {
    id: 'sbs_lovefm',
    broadcaster: 'SBS',
    shortName: '러브FM',
    fullName: 'SBS 러브FM',
    frequency: '103.5 MHz',
    streamCode: 'lovepc/lovefm',
    metadataCode: 'S08',
    scheduleCode: 'Love',
    empathyCode: 'lovefm',
    supportsSongApi: true,
    accent: '#2DD4BF',
  },
  {
    id: 'sbs_gorillam',
    broadcaster: 'SBS',
    shortName: '고릴라디오M',
    fullName: 'SBS 고릴라디오M',
    frequency: '디지털 채널',
    streamCode: 'sbsdmbpc/sbsdmb',
    metadataCode: 'S19',
    scheduleCode: '',
    empathyCode: 'gorealram',
    supportsSongApi: true,
    accent: '#2DD4BF',
  },
];

const STATION_MAP = new Map(STATIONS.map((s) => [s.id, s]));

const CACHE_TTL_MS = 2 * 60 * 60 * 1000;
const LONG_CACHE_TTL_MS = 24 * 60 * 60 * 1000;
let mbcScheduleCache = null;
let mbcScheduleFetchedAt = 0;
const dailyScheduleCache = new Map();
const mbcTouchCodeCache = new Map(); // broadCastId -> { code, fetchedAt }
const mbcProgramPlaylistCache = new Map(); // broadCastId -> { data, fetchedAt }
const kbsPlaylistBbsCache = new Map(); // "source/sname/stype" -> { bbsId, fetchedAt }
const sbsEmpathyCache = new Map(); // empathyCode -> { data, fetchedAt }
const playlistResponseCache = new Map(); // stationId -> { data, fetchedAt }

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.webmanifest': 'application/manifest+json; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
};

const ALLOWED_PROXY_HOST_SUFFIXES = [
  '.imbc.com',
  '.kbs.co.kr',
  '.sbs.co.kr',
];

function isAllowedProxyHost(hostname) {
  const lower = String(hostname || '').toLowerCase();
  return ALLOWED_PROXY_HOST_SUFFIXES.some((suffix) => lower.endsWith(suffix));
}

function getKstNow() {
  const now = new Date();
  const kstMs = now.getTime() + 9 * 60 * 60 * 1000;
  const d = new Date(kstMs);
  const year = d.getUTCFullYear();
  const month = d.getUTCMonth() + 1;
  const day = d.getUTCDate();
  const hour = d.getUTCHours();
  const minute = d.getUTCMinutes();
  const dayOfWeek = d.getUTCDay(); // 0=Sun..6=Sat
  const koreanDays = ['일', '월', '화', '수', '목', '금', '토'];
  return {
    year,
    month,
    day,
    hour,
    minute,
    dayOfWeek,
    koreanDay: koreanDays[dayOfWeek],
    tomorrowKoreanDay: koreanDays[(dayOfWeek + 1) % 7],
    hhmmLabel: `${String(hour).padStart(2, '0')}:${String(minute).padStart(2, '0')}`,
    formatYmd(offsetDays = 0) {
      const shifted = new Date(kstMs + offsetDays * 86400000);
      const y = shifted.getUTCFullYear();
      const m = String(shifted.getUTCMonth() + 1).padStart(2, '0');
      const dd = String(shifted.getUTCDate()).padStart(2, '0');
      // SBS schedule paths use non-padded month/day (e.g. 2027/1/2); padded paths return 403
      return { compact: `${y}${m}${dd}`, slashed: `${y}/${Number(m)}/${Number(dd)}` };
    },
  };
}

function parseHhMm(hhmm) {
  const clean = String(hhmm || '').replace(':', '').trim();
  if (clean.length < 4) return 0;
  const h = Number.parseInt(clean.slice(0, 2), 10) || 0;
  const m = Number.parseInt(clean.slice(2, 4), 10) || 0;
  return h * 60 + m;
}

function formatHhMm(hhmm) {
  const clean = String(hhmm || '').replace(':', '').trim();
  if (clean.length < 4) return hhmm || '';
  const h = Number.parseInt(clean.slice(0, 2), 10);
  const m = Number.parseInt(clean.slice(2, 4), 10);
  if (Number.isNaN(h) || Number.isNaN(m)) return hhmm || '';
  return `${String(h % 24).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

function formatEndHhMm(hhmm) {
  const clean = String(hhmm || '').replace(':', '').trim();
  if (clean === '0000' || clean === '2400') return '24:00';
  return formatHhMm(clean);
}

function makeProgram({
  title,
  startTime,
  endTime,
  liveDay = '',
  imageUrl = '',
  runningMinutes = 60,
  subtitle = '',
  broadCastId = '',
  kbsSource = '',
  kbsSname = '',
  kbsStype = '',
}) {
  const startMinutes = parseHhMm(startTime);
  const rawEnd = parseHhMm(endTime);
  const endMinutes = rawEnd <= startMinutes ? startMinutes + Math.max(1, runningMinutes) : rawEnd;
  return {
    title,
    startTime,
    endTime,
    liveDay,
    imageUrl,
    runningMinutes,
    subtitle,
    broadCastId,
    kbsSource,
    kbsSname,
    kbsStype,
    startMinutes,
    endMinutes,
    formattedTimeRange: `${formatHhMm(startTime)} ~ ${formatEndHhMm(endTime)}`,
  };
}

function pickHttpsUrl(...candidates) {
  for (const c of candidates) {
    if (typeof c === 'string' && (c.startsWith('https://') || c.startsWith('http://'))) {
      return c.replace(/^http:\/\//, 'https://');
    }
  }
  return '';
}

function computeProgress(program, nowMinutes) {
  if (!program) return 0;
  const duration = Math.max(1, program.endMinutes - program.startMinutes);
  const adjustedNow =
    nowMinutes < program.startMinutes && program.endMinutes > 24 * 60
      ? nowMinutes + 24 * 60
      : nowMinutes;
  return Math.max(0, Math.min(1, (adjustedNow - program.startMinutes) / duration));
}

async function fetchText(url, timeoutMs = 8000) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(url, {
      signal: controller.signal,
      headers: {
        'User-Agent': 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15',
        Accept: 'application/json, text/plain, */*',
      },
    });
    if (!res.ok) throw new Error(`Upstream HTTP ${res.status}`);
    return await res.text();
  } finally {
    clearTimeout(timer);
  }
}

async function fetchStreamUrl(station) {
  let streamUrl = '';
  if (station.broadcaster === 'MBC') {
    streamUrl = (
      await fetchText(`https://sminiplay.imbc.com/aacplay.ashx?agent=webapp&channel=${station.streamCode}`)
    ).trim();
  } else if (station.broadcaster === 'KBS') {
    const raw = await fetchText(
      `https://cfpwwwapi.kbs.co.kr/api/v1/landing/live/channel_code/${station.streamCode}`
    );
    const data = JSON.parse(raw);
    const items = data.channel_item || data.channel?.item || [];
    const radioItem =
      items.find((x) => String(x.media_type || '').toLowerCase() === 'radio' && x.service_url) ||
      items.find((x) => x.service_url);
    streamUrl = String(radioItem?.service_url || '').trim();
  } else if (station.broadcaster === 'SBS') {
    streamUrl = (
      await fetchText(
        `https://apis.sbs.co.kr/play-api/1.0/livestream/${station.streamCode}?protocol=hls&ssl=Y`
      )
    ).trim();
  }

  if (!streamUrl.startsWith('http://') && !streamUrl.startsWith('https://')) {
    throw new Error('유효한 스트림 URL을 가져오지 못했습니다.');
  }
  return streamUrl;
}

async function getMbcScheduleByChannel(forceRefresh) {
  const now = Date.now();
  if (!forceRefresh && mbcScheduleCache && now - mbcScheduleFetchedAt < CACHE_TTL_MS) {
    return mbcScheduleCache;
  }
  const raw = await fetchText('https://miniapi.imbc.com/Schedule/schedulelist');
  const arr = JSON.parse(raw);
  const grouped = {};
  for (const item of arr) {
    const ch = String(item.Channel || '').trim().toUpperCase();
    const title = String(item.ProgramTitle || '').trim();
    const startTime = String(item.StartTime || '').trim();
    const endTime = String(item.EndTime || '').trim();
    const liveDay = String(item.LiveDays || '').trim();
    if (!ch || !title || startTime.length < 4 || endTime.length < 4) continue;
    const prog = makeProgram({
      title,
      startTime,
      endTime,
      liveDay,
      imageUrl: pickHttpsUrl(
        item.NewHDPicture,
        item.HDPicture,
        item.Picture,
        item.MiniAppPicture,
        item.ThumbnailPicture
      ),
      runningMinutes: Number.parseInt(item.RunningTime, 10) || 60,
      broadCastId: String(item.BroadCastID || '').trim(),
    });
    if (!grouped[ch]) grouped[ch] = [];
    grouped[ch].push(prog);
  }
  if (Object.keys(grouped).length > 0) {
    mbcScheduleCache = grouped;
    mbcScheduleFetchedAt = now;
  }
  return mbcScheduleCache || {};
}

async function fetchMbcCurrentSong(channelCode) {
  const raw = (await fetchText('https://miniapi.imbc.com/music/somitem')).trim();
  if (!raw.startsWith('[')) return null;
  const arr = JSON.parse(raw);
  const item = arr.find((x) => String(x.Channel || '').toUpperCase() === channelCode.toUpperCase());
  if (!item || !item.SomItem) return null;

  const rawText = String(item.SomItem).trim();
  const cleaned = rawText.replace(/^[♬♪]\s*/, '').trim();
  const sepIdx = cleaned.indexOf(' - ');
  const title = sepIdx > 0 ? cleaned.slice(0, sepIdx).trim() : cleaned;
  const artist = sepIdx > 0 ? cleaned.slice(sepIdx + 3).trim() : '';

  return {
    logCd: String(item.LogCD || cleaned),
    rawText,
    title,
    artist,
    regDate: String(item.RegDate || '').trim(),
  };
}

async function fetchMbcMetadata(station, kst, forceRefresh) {
  const grouped = await getMbcScheduleByChannel(forceRefresh);
  const weekly = grouped[station.metadataCode.toUpperCase()] || [];
  const todayList = weekly
    .filter((p) => p.liveDay === kst.koreanDay)
    .sort((a, b) => a.startMinutes - b.startMinutes);

  const nowMinutes = kst.hour * 60 + kst.minute;
  const currentIdx = todayList.findIndex(
    (p) => nowMinutes >= p.startMinutes && nowMinutes < p.endMinutes
  );

  const currentProgram = currentIdx >= 0 ? todayList[currentIdx] : null;
  let nextProgram = null;
  if (currentIdx >= 0 && currentIdx + 1 < todayList.length) {
    nextProgram = todayList[currentIdx + 1];
  } else if (currentIdx >= 0) {
    const tomorrow = weekly
      .filter((p) => p.liveDay === kst.tomorrowKoreanDay)
      .sort((a, b) => a.startMinutes - b.startMinutes);
    nextProgram = tomorrow[0] || null;
  } else {
    nextProgram = todayList.find((p) => p.startMinutes > nowMinutes) || null;
  }

  let currentSong = null;
  try {
    currentSong = await fetchMbcCurrentSong(station.metadataCode);
  } catch {
    currentSong = null;
  }

  // Fallback: when MBC realtime somitem is empty, use latest song from today's program playlist
  if (!currentSong && currentProgram?.broadCastId) {
    try {
      const todayIso = `${kst.year}-${String(kst.month).padStart(2, '0')}-${String(kst.day).padStart(2, '0')}`;
      const mbcPl = await fetchMbcTodayPlaylistCached(currentProgram.broadCastId);
      if (mbcPl && mbcPl.dateIso === todayIso && mbcPl.items.length > 0) {
        const latest = mbcPl.items[0]; // already newest-first
        currentSong = {
          logCd: `mbc_pl_${currentProgram.broadCastId}_${latest.order}`,
          rawText: latest.artist ? `${latest.title} - ${latest.artist}` : latest.title,
          title: latest.title,
          artist: latest.artist,
          regDate: '',
          sourceTag: '오늘 선곡표 최신곡',
        };
      }
    } catch {
      // Ignore fallback errors
    }
  }

  return {
    stationId: station.id,
    currentProgram,
    nextProgram,
    todaySchedule: todayList,
    programProgress: computeProgress(currentProgram, nowMinutes),
    currentSong,
    updatedTimeLabel: kst.hhmmLabel,
  };
}

async function getKbsDailySchedule(channelCode, dateCompact, forceRefresh) {
  const key = `kbs_${channelCode}_${dateCompact}`;
  const now = Date.now();
  const cached = dailyScheduleCache.get(key);
  if (!forceRefresh && cached && now - cached.fetchedAt < CACHE_TTL_MS) {
    return cached.programs;
  }

  const url =
    `https://static.api.kbs.co.kr/mediafactory/v1/schedule/weekly?rtype=json` +
    `&channel_code=${channelCode}&program_planned_date_from=${dateCompact}` +
    `&program_planned_date_to=${dateCompact}&local_station_code=00`;
  const raw = (await fetchText(url)).trim();
  if (!raw.startsWith('[')) return [];
  const rootArr = JSON.parse(raw);
  const programs = [];
  for (const dayObj of rootArr) {
    for (const item of dayObj.schedules || []) {
      const title = String(item.program_title || item.programming_table_title || '').trim();
      const startRaw = String(item.program_planned_start_time || '').trim();
      const endRaw = String(item.program_planned_end_time || '').trim();
      if (!title || startRaw.length < 4 || endRaw.length < 4) continue;
      const actor = String(item.program_actor || '').trim();
      const subtitle = String(item.program_subtitle || '').trim() || (actor ? `진행: ${actor}` : '');
      programs.push(
        makeProgram({
          title,
          startTime: startRaw.slice(0, 4),
          endTime: endRaw.slice(0, 4),
          imageUrl: pickHttpsUrl(item.image_w),
          runningMinutes: Number.parseInt(item.program_planned_duration_m, 10) || 60,
          subtitle,
          kbsSource: String(item.source || '').trim(),
          kbsSname: String(item.sname || '').trim(),
          kbsStype: String(item.stype || '').trim(),
        })
      );
    }
  }
  programs.sort((a, b) => a.startMinutes - b.startMinutes);
  if (programs.length > 0) {
    dailyScheduleCache.set(key, { programs, fetchedAt: now });
  }
  return programs;
}

async function fetchKbsOnAirNow(channelCode) {
  const url = `https://static.api.kbs.co.kr/mediafactory/v1/schedule/onair_now?channel_code=${channelCode}&local_station_code=00`;
  const raw = (await fetchText(url)).trim();
  if (!raw.startsWith('[')) return null;
  const arr = JSON.parse(raw);
  const item = arr[0]?.schedules?.[0];
  if (!item) return null;
  const title = String(item.program_title || '').trim();
  const startRaw = String(item.program_planned_start_time || '').trim();
  const endRaw = String(item.program_planned_end_time || '').trim();
  if (!title || startRaw.length < 4 || endRaw.length < 4) return null;
  const actor = String(item.program_actor || '').trim();
  return makeProgram({
    title,
    startTime: startRaw.slice(0, 4),
    endTime: endRaw.slice(0, 4),
    imageUrl: pickHttpsUrl(item.image_w),
    runningMinutes: Number.parseInt(item.program_planned_duration_m, 10) || 60,
    subtitle: actor ? `진행: ${actor}` : '',
    kbsSource: String(item.source || '').trim(),
    kbsSname: String(item.sname || '').trim(),
    kbsStype: String(item.stype || '').trim(),
  });
}

async function fetchKbsMetadata(station, kst, forceRefresh) {
  const offset = kst.hour < 5 ? -1 : 0;
  const dateCompact = kst.formatYmd(offset).compact;
  const nowMinutes = (kst.hour < 5 ? kst.hour + 24 : kst.hour) * 60 + kst.minute;

  const todayList = await getKbsDailySchedule(station.metadataCode, dateCompact, forceRefresh);
  const currentIdx = todayList.findIndex(
    (p) => nowMinutes >= p.startMinutes && nowMinutes < p.endMinutes
  );

  let currentProgram = currentIdx >= 0 ? todayList[currentIdx] : null;
  const nextProgram =
    currentIdx >= 0 && currentIdx + 1 < todayList.length
      ? todayList[currentIdx + 1]
      : todayList.find((p) => p.startMinutes > nowMinutes) || null;

  if (!currentProgram) {
    try {
      currentProgram = await fetchKbsOnAirNow(station.metadataCode);
    } catch {
      currentProgram = null;
    }
  }

  return {
    stationId: station.id,
    currentProgram,
    nextProgram,
    todaySchedule: todayList,
    programProgress: computeProgress(currentProgram, nowMinutes),
    currentSong: null,
    updatedTimeLabel: kst.hhmmLabel,
  };
}

async function getSbsDailySchedule(scheduleCode, dateSlashed, forceRefresh) {
  const key = `sbs_${scheduleCode}_${dateSlashed}`;
  const now = Date.now();
  const cached = dailyScheduleCache.get(key);
  if (!forceRefresh && cached && now - cached.fetchedAt < CACHE_TTL_MS) {
    return cached.programs;
  }

  const raw = (
    await fetchText(`https://static.cloud.sbs.co.kr/schedule/${dateSlashed}/${scheduleCode}.json`)
  ).trim();
  if (!raw.startsWith('[')) return [];
  const arr = JSON.parse(raw);
  const programs = [];
  for (const item of arr) {
    const title = String(item.title || '').trim();
    const start = String(item.start_time || '').replace(':', '').trim();
    const end = String(item.end_time || '').replace(':', '').trim();
    if (!title || start.length < 4 || end.length < 4) continue;
    programs.push(
      makeProgram({
        title,
        startTime: start,
        endTime: end,
        imageUrl: pickHttpsUrl(item.program_image, item.circle_image),
      })
    );
  }
  programs.sort((a, b) => a.startMinutes - b.startMinutes);
  if (programs.length > 0) {
    dailyScheduleCache.set(key, { programs, fetchedAt: now });
  }
  return programs;
}

async function fetchSbsOnAir(channelId) {
  const raw = await fetchText(`https://static.apis.sbs.co.kr/play-api/1.0/onair/channel/${channelId}`);
  const info = JSON.parse(raw)?.onair?.info;
  if (!info || !info.title) return null;
  const start = String(info.starttime || '00:00').replace(':', '').trim() || '0000';
  const end = String(info.endtime || '24:00').replace(':', '').trim() || '2400';
  return makeProgram({
    title: String(info.title).trim(),
    startTime: start,
    endTime: end,
    imageUrl: pickHttpsUrl(info.thumbs?.['640'], info.program_image, info.thumbimg),
    subtitle: String(info.guest_name || '').trim(),
  });
}

function decodeHtmlEntities(str) {
  return String(str || '')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/&nbsp;/g, ' ')
    .replace(/&#(\d+);/g, (_m, n) => String.fromCharCode(Number(n)))
    .trim();
}

function formatYmdHmsTime(numOrStr) {
  const s = String(numOrStr || '').replace(/\D/g, '');
  if (s.length >= 12) {
    return `${s.slice(8, 10)}:${s.slice(10, 12)}`;
  }
  return '';
}

async function fetchSbsEmpathyPlaylist(empathyCode) {
  if (!empathyCode) return null;
  const now = Date.now();
  const cached = sbsEmpathyCache.get(empathyCode);
  if (cached && now - cached.fetchedAt < 25 * 1000) {
    return cached.data;
  }

  const html = await fetchText(
    `https://web.gorealra.sbs.co.kr/share/empathylog?c=${encodeURIComponent(empathyCode)}`
  );
  const match = html.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/);
  if (!match) return null;

  const nextData = JSON.parse(match[1]);
  const interactionData = nextData?.props?.pageProps?.interactionData;
  const rawList = Array.isArray(interactionData?.playlist) ? interactionData.playlist : [];
  const onair = interactionData?.onair || null;

  const items = rawList
    .filter((x) => x && x.SONG_TITLE && x.DISPLAY_YN !== 'N')
    .map((x) => {
      const timeStr = formatYmdHmsTime(x.START_TIME || x.REG_DATE);
      const regStr = String(x.START_TIME || x.REG_DATE || '');
      const regDate =
        regStr.length >= 12
          ? `${regStr.slice(0, 4)}-${regStr.slice(4, 6)}-${regStr.slice(6, 8)} ${regStr.slice(8, 10)}:${regStr.slice(10, 12)}`
          : '';
      return {
        id: String(x.SBS_SEQ || x._id || x.SONG_TITLE),
        title: String(x.SONG_TITLE).trim(),
        artist: String(x.DISPLAY_NAME || x.ARTIST_NAME || '').trim(),
        time: timeStr,
        regDate,
        albumImg: pickHttpsUrl(x.ALBUM_IMG),
      };
    })
    .reverse();

  const result = {
    programTitle: String(onair?.title || '').trim(),
    dateLabel: onair?.real_date
      ? `${String(onair.real_date).slice(0, 4)}-${String(onair.real_date).slice(4, 6)}-${String(onair.real_date).slice(6, 8)} 실시간`
      : '실시간 선곡표',
    items,
  };
  sbsEmpathyCache.set(empathyCode, { data: result, fetchedAt: now });
  return result;
}

async function fetchSbsMetadata(station, kst, forceRefresh) {
  const offset = kst.hour < 1 ? -1 : 0;
  const dateSlashed = kst.formatYmd(offset).slashed;
  const nowMinutes = (kst.hour < 1 ? kst.hour + 24 : kst.hour) * 60 + kst.minute;

  let todayList = [];
  if (station.scheduleCode) {
    try {
      todayList = await getSbsDailySchedule(station.scheduleCode, dateSlashed, forceRefresh);
    } catch {
      todayList = [];
    }
  }

  let onAirInfo = null;
  try {
    onAirInfo = await fetchSbsOnAir(station.metadataCode);
  } catch {
    onAirInfo = null;
  }

  let currentSong = null;
  try {
    const sbsPl = await fetchSbsEmpathyPlaylist(station.empathyCode);
    const latest = sbsPl?.items?.[0];
    if (latest) {
      currentSong = {
        logCd: latest.id,
        rawText: latest.artist ? `${latest.title} - ${latest.artist}` : latest.title,
        title: latest.title,
        artist: latest.artist,
        regDate: latest.regDate,
      };
    }
  } catch {
    currentSong = null;
  }

  const currentIdx = todayList.findIndex(
    (p) => nowMinutes >= p.startMinutes && nowMinutes < p.endMinutes
  );
  const scheduleCurrent = currentIdx >= 0 ? todayList[currentIdx] : null;

  let currentProgram = null;
  if (onAirInfo && scheduleCurrent) {
    currentProgram = {
      ...onAirInfo,
      imageUrl: onAirInfo.imageUrl || scheduleCurrent.imageUrl,
    };
  } else {
    currentProgram = onAirInfo || scheduleCurrent;
  }

  const nextProgram =
    currentIdx >= 0 && currentIdx + 1 < todayList.length
      ? todayList[currentIdx + 1]
      : todayList.find((p) => p.startMinutes > nowMinutes) || null;

  return {
    stationId: station.id,
    currentProgram,
    nextProgram,
    todaySchedule: todayList,
    programProgress: computeProgress(currentProgram, nowMinutes),
    currentSong,
    updatedTimeLabel: kst.hhmmLabel,
  };
}

async function getMbcTouchCode(broadCastId) {
  if (!broadCastId) return '';
  const now = Date.now();
  const cached = mbcTouchCodeCache.get(broadCastId);
  if (cached && now - cached.fetchedAt < LONG_CACHE_TTL_MS) {
    return cached.code;
  }
  const raw = await fetchText(
    `https://control.imbc.com/Radio/Template/Main?bid=${encodeURIComponent(broadCastId)}`
  );
  const json = JSON.parse(raw);
  const code = String(json.TouchCode || json.touchCode || '').trim();
  mbcTouchCodeCache.set(broadCastId, { code, fetchedAt: now });
  return code;
}

async function fetchMbcTodayPlaylistCached(broadCastId) {
  if (!broadCastId) return null;
  const now = Date.now();
  const cached = mbcProgramPlaylistCache.get(broadCastId);
  if (cached && now - cached.fetchedAt < 60 * 1000) {
    return cached.data;
  }

  const touchCode = await getMbcTouchCode(broadCastId);
  if (!touchCode) return null;

  const listHtml = await fetchText(
    `https://miniweb.imbc.com/Music?page=1&progCode=${encodeURIComponent(touchCode)}`
  );
  const rowMatch = listHtml.match(
    /<tr[^>]*>\s*<td[^>]*>\s*(\d{4}-\d{2}-\d{2})\s*<\/td>\s*<td[^>]*>\s*<a[^>]*href=['"](\/Music\/View\?seqID=\d+&(?:amp;)?progCode=[^'"]+)['"][\s\S]*?<p[^>]*class=['"][^'"]*title[^'"]*['"][^>]*>([\s\S]*?)<\/p>/i
  );
  const fallbackMatch =
    rowMatch ||
    listHtml.match(
      /href=['"](\/Music\/View\?seqID=\d+&(?:amp;)?progCode=[^'"]+)['"][\s\S]*?<p[^>]*class=['"][^'"]*title[^'"]*['"][^>]*>([\s\S]*?)<\/p>/i
    );
  if (!fallbackMatch) return null;

  const dateIso = rowMatch ? rowMatch[1] : '';
  const viewPath = (rowMatch ? rowMatch[2] : fallbackMatch[1]).replace(/&amp;/g, '&');
  const dateLabel = decodeHtmlEntities(
    (rowMatch ? rowMatch[3] : fallbackMatch[2]).replace(/<[^>]+>/g, '')
  );

  const viewHtml = await fetchText(`https://miniweb.imbc.com${viewPath}`);
  const items = [];
  const tbodyMatch = viewHtml.match(/<tbody[^>]*>([\s\S]*?)<\/tbody>/i);
  if (tbodyMatch) {
    const rowRe = /<tr[^>]*>([\s\S]*?)<\/tr>/gi;
    let rowM;
    while ((rowM = rowRe.exec(tbodyMatch[1])) !== null) {
      const rowHtml = rowM[1];
      const numM = rowHtml.match(/<td[^>]*>\s*(\d+)\s*<\/td>/i);
      const titleM = rowHtml.match(/<p[^>]*class=['"][^'"]*title[^'"]*['"][^>]*>([\s\S]*?)<\/p>/i);
      const singerM = rowHtml.match(/<p[^>]*class=['"][^'"]*singer[^'"]*['"][^>]*>([\s\S]*?)<\/p>/i);
      const title = titleM ? decodeHtmlEntities(titleM[1].replace(/<[^>]+>/g, '')) : '';
      const artist = singerM ? decodeHtmlEntities(singerM[1].replace(/<[^>]+>/g, '')) : '';
      if (title) {
        const order = numM ? Number(numM[1]) : items.length + 1;
        items.push({
          order,
          title,
          artist,
          time: `#${order}`,
        });
      }
    }
  }

  const data = {
    dateIso,
    dateLabel,
    sourceUrl: `https://miniweb.imbc.com${viewPath}`,
    items: items.reverse(),
  };
  mbcProgramPlaylistCache.set(broadCastId, { data, fetchedAt: now });
  return data;
}

async function fetchMbcProgramPlaylist(station, currentProgram, currentSong) {
  let mbcPl = null;
  const bid = currentProgram?.broadCastId || '';
  if (bid) {
    try {
      mbcPl = await fetchMbcTodayPlaylistCached(bid);
    } catch {
      mbcPl = null;
    }
  }

  const items = mbcPl?.items || [];
  const isRealtime = Boolean(currentSong && !currentSong.sourceTag);
  const note =
    items.length === 0 && !currentSong
      ? '뉴스·시사 프로그램이거나 아직 선곡표가 등록되지 않았습니다.'
      : '';

  return {
    stationId: station.id,
    programTitle: currentProgram?.title || station.fullName,
    dateLabel: mbcPl?.dateLabel || '실시간 선곡',
    isRealtime,
    notice: '',
    sourceUrl: mbcPl?.sourceUrl || '',
    currentSong: currentSong
      ? {
          title: currentSong.title,
          artist: currentSong.artist,
          time:
            currentSong.regDate?.length >= 16
              ? currentSong.regDate.slice(11, 16)
              : currentSong.sourceTag || '',
        }
      : null,
    items,
    note,
  };
}

async function getKbsPlaylistBbsId(source, sname, stype) {
  if (!source || !sname || !stype) return '';
  const key = `${source}/${sname}/${stype}`;
  const now = Date.now();
  const cached = kbsPlaylistBbsCache.get(key);
  if (cached && now - cached.fetchedAt < LONG_CACHE_TTL_MS) {
    return cached.bbsId;
  }

  const url =
    `https://pprogramapi.kbs.co.kr/api/v1/page?platform=M` +
    `&source=${encodeURIComponent(source)}&sname=${encodeURIComponent(sname)}` +
    `&stype=${encodeURIComponent(stype)}&page_type=index`;
  const raw = await fetchText(url);
  const page = JSON.parse(raw);
  const menus = page?.data?.program_menu || [];
  let bbsId = '';

  for (const menu of menus) {
    const candidates = [menu, ...(Array.isArray(menu.subitems) ? menu.subitems : [])];
    for (const item of candidates) {
      const title = String(item?.title || '');
      const u = String(item?.url || '');
      if (title.includes('선곡')) {
        const m = u.match(/bbs_loc=([^,&]+)/);
        if (m) {
          bbsId = m[1];
          break;
        }
      }
    }
    if (bbsId) break;
  }

  kbsPlaylistBbsCache.set(key, { bbsId, fetchedAt: now });
  return bbsId;
}

function isKbsNoiseLine(line) {
  const s = line.trim();
  if (s.length < 2) return true;
  // Pure punctuation or stray symbols like ">", "*", "---"
  if (/^[\s><\-_=*•·~!?.,:;'"()[\]{}💛💙❤️💚💜🧡🤍🖤🎵🎶♪♬★☆■◆▶◀●○]+$/.test(s)) return true;
  // Section/part headers such as "💛1부", "💛 2부", "::1, 2부::", "<3,4부>", "[1부]", "1,2부"
  const strippedDecor = s
    .replace(/^[^가-힣A-Za-z0-9]+/, '')
    .replace(/[^가-힣A-Za-z0-9]+$/, '')
    .trim();
  if (/^(?:\d+(?:\s*[,·~&]\s*\d+)*\s*부|오프닝|클로징|코너|신청곡|선곡표)$/.test(strippedDecor)) {
    return true;
  }
  return false;
}

function parseKbsPlaylistPost(postContents) {
  const unescaped = decodeHtmlEntities(postContents || '');
  const withNewlines = unescaped.replace(/<(?:br\s*\/?|\/p|\/div|\/tr|\/li)>/gi, '\n');
  const stripped = withNewlines.replace(/<[^>]+>/g, ' ');
  const lines = stripped
    .split(/\r?\n/)
    .map((l) => l.replace(/\s+/g, ' ').trim())
    .filter(Boolean);

  const stopRe = /선물\s*당첨|당첨자|선물방|모바일\s*쿠폰|\[일반사연\]|청취자\s*선물|상품\s*안내/;

  // Mode A: Numbered multi-line classic/gugak style ("1." on its own line, followed by title & "/ performer")
  const standaloneNumIndices = [];
  for (let i = 0; i < lines.length; i++) {
    if (stopRe.test(lines[i])) break;
    if (/^\d+\.$/.test(lines[i])) {
      standaloneNumIndices.push(i);
    }
  }

  if (standaloneNumIndices.length >= 2) {
    const items = [];
    for (let k = 0; k < standaloneNumIndices.length; k++) {
      const startIdx = standaloneNumIndices[k] + 1;
      const endIdx =
        k + 1 < standaloneNumIndices.length ? standaloneNumIndices[k + 1] : lines.length;
      const block = [];
      for (let j = startIdx; j < endIdx; j++) {
        if (stopRe.test(lines[j])) break;
        if (!isKbsNoiseLine(lines[j])) block.push(lines[j]);
      }
      if (block.length === 0) continue;
      const titleLine = block[0].replace(/^\/\s*/, '').trim();
      const performerLine = block.slice(1).find((l) => l.startsWith('/')) || '';
      const artist = performerLine.replace(/^\/\s*/, '').trim();
      if (titleLine) {
        const order = items.length + 1;
        items.push({ order, title: titleLine, artist, time: `#${order}` });
      }
      if (items.length >= 40) break;
    }
    if (items.length > 0) return items;
  }

  // Mode B: Standard pop/radio format ("곡명 / 가수", "가수 / 곡명", "곡명 - 가수")
  const items = [];
  for (const line of lines) {
    if (stopRe.test(line)) break;
    if (isKbsNoiseLine(line)) continue;
    if (line.length > 140) continue;

    const cleanLine = line.replace(/^\d+[.)]\s*/, '').trim();
    if (isKbsNoiseLine(cleanLine)) continue;

    const wideSlash = cleanLine.indexOf(' / ');
    const tightSlash = wideSlash >= 0 ? wideSlash : cleanLine.indexOf('/');
    const dashIdx = cleanLine.indexOf(' - ');

    let title = '';
    let artist = '';
    if (tightSlash > 0 && tightSlash < cleanLine.length - 1) {
      const left = cleanLine.slice(0, tightSlash).trim();
      const right = cleanLine.slice(tightSlash + (wideSlash >= 0 ? 3 : 1)).trim();
      if (left && right) {
        title = left;
        artist = right;
      }
    } else if (dashIdx > 0 && dashIdx < cleanLine.length - 3) {
      const left = cleanLine.slice(0, dashIdx).trim();
      const right = cleanLine.slice(dashIdx + 3).trim();
      if (left && right) {
        title = left;
        artist = right;
      }
    }

    // Only accept lines that actually look like "A / B" or "A - B" song rows (skips prose/poems/announcements)
    if (title) {
      const order = items.length + 1;
      items.push({ order, title, artist, time: `#${order}` });
    }
    if (items.length >= 40) break;
  }
  return items;
}

async function fetchKbsProgramPlaylist(station, currentProgram, kst) {
  let dateLabel = '';
  let items = [];
  let sourceUrl = '';
  let isTodayPost = false;

  if (currentProgram?.kbsSource && currentProgram?.kbsSname && currentProgram?.kbsStype) {
    try {
      const bbsId = await getKbsPlaylistBbsId(
        currentProgram.kbsSource,
        currentProgram.kbsSname,
        currentProgram.kbsStype
      );
      if (bbsId) {
        const raw = await fetchText(
          `https://pbbsapi.kbs.co.kr/board/v1/list?bbs_id=${encodeURIComponent(bbsId)}&page=1&page_size=6`
        );
        const json = JSON.parse(raw);
        const posts = Array.isArray(json.data) ? json.data : [];
        const regularPosts = posts.filter((p) => !p.notice_order || Number(p.notice_order) === 0);
        const pool = regularPosts.length > 0 ? regularPosts : posts;

        const todayPatterns = [
          `${kst.month}월 ${kst.day}일`,
          `${kst.month}월${kst.day}일`,
          `${String(kst.month).padStart(2, '0')}.${String(kst.day).padStart(2, '0')}`,
          `${kst.year}-${String(kst.month).padStart(2, '0')}-${String(kst.day).padStart(2, '0')}`,
        ];
        const todayMatch = pool.find((p) => {
          const t = decodeHtmlEntities(p.post_title || '');
          return todayPatterns.some((pat) => t.includes(pat));
        });
        isTodayPost = Boolean(todayMatch);
        const picked = todayMatch || pool[0];

        if (picked) {
          dateLabel = decodeHtmlEntities(picked.post_title || '').trim();
          sourceUrl = pickHttpsUrl(picked.link_url || json.link_url || '');
          items = parseKbsPlaylistPost(picked.post_contents || '');
        }
      }
    } catch {
      items = [];
    }
  }

  let notice = '';
  let note = '';
  if (items.length > 0) {
    notice = isTodayPost
      ? 'KBS는 실시간 곡 API가 없어 공식 선곡표 게시판 기준 목록을 표시합니다.'
      : `KBS는 실시간 선곡 미제공 · 가장 최근 게시된 [${dateLabel}] 선곡표입니다.`;
  } else {
    note =
      '시사·토크 프로그램이거나 KBS 공식 게시판에 아직 선곡표가 등록되지 않았습니다.';
  }

  return {
    stationId: station.id,
    programTitle: currentProgram?.title || station.fullName,
    dateLabel: dateLabel || '프로그램 선곡표',
    isRealtime: false,
    notice,
    sourceUrl,
    currentSong: null,
    items,
    note,
  };
}

async function fetchStationPlaylist(station, forceRefresh) {
  const now = Date.now();
  const cached = playlistResponseCache.get(station.id);
  if (!forceRefresh && cached && now - cached.fetchedAt < 25 * 1000) {
    return cached.data;
  }

  const kst = getKstNow();
  const meta = await fetchMetadata(station, false);

  let result;
  if (station.broadcaster === 'SBS') {
    const sbsPl = await fetchSbsEmpathyPlaylist(station.empathyCode).catch(() => null);
    const items = (sbsPl?.items || []).map((x, i, arr) => ({
      order: arr.length - i,
      title: x.title,
      artist: x.artist,
      time: x.time,
      albumImg: x.albumImg,
    }));
    const latest = items[0] || null;
    result = {
      stationId: station.id,
      programTitle: sbsPl?.programTitle || meta.currentProgram?.title || station.fullName,
      dateLabel: sbsPl?.dateLabel || '실시간 선곡표',
      isRealtime: true,
      currentSong: latest
        ? { title: latest.title, artist: latest.artist, time: latest.time }
        : null,
      items,
      note: items.length === 0 ? '현재 등록된 선곡이 없습니다.' : '',
    };
  } else if (station.broadcaster === 'MBC') {
    result = await fetchMbcProgramPlaylist(station, meta.currentProgram, meta.currentSong);
  } else {
    result = await fetchKbsProgramPlaylist(station, meta.currentProgram, kst);
  }

  playlistResponseCache.set(station.id, { data: result, fetchedAt: now });
  return result;
}

async function fetchMetadata(station, forceRefresh) {
  const kst = getKstNow();
  if (station.broadcaster === 'MBC') {
    return fetchMbcMetadata(station, kst, forceRefresh);
  }
  if (station.broadcaster === 'KBS') {
    return fetchKbsMetadata(station, kst, forceRefresh);
  }
  return fetchSbsMetadata(station, kst, forceRefresh);
}

async function handleHlsProxy(reqUrl, res) {
  const target = reqUrl.searchParams.get('url');
  if (!target) {
    return sendJson(res, 400, { error: 'Missing url parameter' });
  }

  let parsed;
  try {
    parsed = new URL(target);
  } catch {
    return sendJson(res, 400, { error: 'Invalid url parameter' });
  }

  if ((parsed.protocol !== 'https:' && parsed.protocol !== 'http:') || !isAllowedProxyHost(parsed.hostname)) {
    return sendJson(res, 403, { error: 'Host not permitted' });
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 10000);
  try {
    const upstream = await fetch(parsed.toString(), {
      signal: controller.signal,
      headers: {
        'User-Agent': 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15',
      },
    });
    if (!upstream.ok) {
      res.writeHead(upstream.status, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end(`Upstream error ${upstream.status}`);
      return;
    }

    const contentType = upstream.headers.get('content-type') || 'application/octet-stream';
    const isPlaylist =
      parsed.pathname.toLowerCase().includes('.m3u8') ||
      contentType.toLowerCase().includes('mpegurl');

    if (isPlaylist) {
      const text = await upstream.text();
      const rewritten = text
        .split(/\r?\n/)
        .map((line) => {
          const trimmed = line.trim();
          if (!trimmed || trimmed.startsWith('#')) {
            return line;
          }
          const resolved = new URL(trimmed, parsed).toString();
          return `/api/hls-proxy?url=${encodeURIComponent(resolved)}`;
        })
        .join('\n');

      res.writeHead(200, {
        'Content-Type': 'application/vnd.apple.mpegurl; charset=utf-8',
        'Cache-Control': 'no-store',
        'Access-Control-Allow-Origin': '*',
      });
      res.end(rewritten);
    } else {
      const buf = Buffer.from(await upstream.arrayBuffer());
      res.writeHead(200, {
        'Content-Type': contentType,
        'Content-Length': buf.length,
        'Cache-Control': 'no-store',
        'Access-Control-Allow-Origin': '*',
      });
      res.end(buf);
    }
  } catch (err) {
    sendJson(res, 502, { error: 'Stream proxy failed' });
  } finally {
    clearTimeout(timer);
  }
}

function sendJson(res, status, data) {
  const payload = JSON.stringify(data);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  res.end(payload);
}

function serveStatic(reqPath, res) {
  const cleanPath = reqPath === '/' ? '/index.html' : reqPath;
  const fullPath = path.normalize(path.join(PUBLIC_DIR, cleanPath));
  if (!fullPath.startsWith(PUBLIC_DIR)) {
    res.writeHead(403);
    res.end('Forbidden');
    return;
  }

  fs.readFile(fullPath, (err, content) => {
    if (err) {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('Not Found');
      return;
    }
    const ext = path.extname(fullPath).toLowerCase();
    const cacheControl =
      ext === '.png' || ext === '.svg' || ext === '.ico'
        ? 'public, max-age=86400'
        : 'no-cache';
    res.writeHead(200, {
      'Content-Type': MIME_TYPES[ext] || 'application/octet-stream',
      'Cache-Control': cacheControl,
    });
    res.end(content);
  });
}

const server = http.createServer(async (req, res) => {
  try {
    const reqUrl = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
    const pathname = reqUrl.pathname;

    if (pathname === '/healthz') {
      return sendJson(res, 200, { ok: true });
    }

    if (pathname === '/api/stations') {
      return sendJson(res, 200, { stations: STATIONS });
    }

    if (pathname === '/api/stream') {
      const id = reqUrl.searchParams.get('id') || 'mbc_sfm';
      const station = STATION_MAP.get(id);
      if (!station) {
        return sendJson(res, 404, { error: 'Unknown station' });
      }
      try {
        const streamUrl = await fetchStreamUrl(station);
        return sendJson(res, 200, {
          stationId: station.id,
          streamUrl,
          proxyUrl: `/api/hls-proxy?url=${encodeURIComponent(streamUrl)}`,
        });
      } catch (err) {
        return sendJson(res, 502, { error: `${station.fullName} 스트림 연결에 실패했습니다.` });
      }
    }

    if (pathname === '/api/metadata') {
      const id = reqUrl.searchParams.get('id') || 'mbc_sfm';
      const force = reqUrl.searchParams.get('force') === '1';
      const station = STATION_MAP.get(id);
      if (!station) {
        return sendJson(res, 404, { error: 'Unknown station' });
      }
      try {
        const metadata = await fetchMetadata(station, force);
        return sendJson(res, 200, metadata);
      } catch (err) {
        return sendJson(res, 502, { error: '편성 정보를 불러오지 못했습니다.' });
      }
    }

    if (pathname === '/api/playlist') {
      const id = reqUrl.searchParams.get('id') || 'mbc_sfm';
      const force = reqUrl.searchParams.get('force') === '1';
      const station = STATION_MAP.get(id);
      if (!station) {
        return sendJson(res, 404, { error: 'Unknown station' });
      }
      try {
        const playlist = await fetchStationPlaylist(station, force);
        return sendJson(res, 200, playlist);
      } catch (err) {
        return sendJson(res, 502, { error: '선곡표를 불러오지 못했습니다.' });
      }
    }

    if (pathname === '/api/hls-proxy') {
      return await handleHlsProxy(reqUrl, res);
    }

    return serveStatic(pathname, res);
  } catch (err) {
    sendJson(res, 500, { error: 'Internal server error' });
  }
});

server.listen(PORT, HOST, () => {
  console.log(`Korea Radio server listening at http://localhost:${PORT}`);
});
