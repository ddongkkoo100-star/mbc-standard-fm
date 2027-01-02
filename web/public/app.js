'use strict';

(function () {
  const STORAGE_KEY_STATION = 'kr_radio_last_station_v1';
  const STORAGE_KEY_TIP_DISMISSED = 'kr_radio_ios_tip_dismissed_v1';
  const BROADCASTERS = ['MBC', 'KBS', 'SBS'];
  const BROADCASTER_ACCENTS = {
    MBC: '#38BDF8',
    KBS: '#60A5FA',
    SBS: '#2DD4BF',
  };

  const els = {
    audio: document.getElementById('radioAudio'),
    onAirBadge: document.getElementById('onAirBadge'),
    onAirBadgeText: document.getElementById('onAirBadgeText'),
    stationTitle: document.getElementById('stationTitle'),
    stationSub: document.getElementById('stationSub'),
    broadcasterTabs: document.getElementById('broadcasterTabs'),
    channelChips: document.getElementById('channelChips'),
    artworkWrap: document.getElementById('artworkWrap'),
    programArtwork: document.getElementById('programArtwork'),
    artworkPlaceholder: document.getElementById('artworkPlaceholder'),
    placeholderTitle: document.getElementById('placeholderTitle'),
    placeholderFreq: document.getElementById('placeholderFreq'),
    programTitle: document.getElementById('programTitle'),
    programTime: document.getElementById('programTime'),
    progressTrack: document.getElementById('progressTrack'),
    progressFill: document.getElementById('progressFill'),
    nextProgramRow: document.getElementById('nextProgramRow'),
    nextProgramText: document.getElementById('nextProgramText'),
    infoIconBox: document.getElementById('infoIconBox'),
    eqBars: document.getElementById('eqBars'),
    musicIcon: document.getElementById('musicIcon'),
    infoCardLabel: document.getElementById('infoCardLabel'),
    updatedTimeLabel: document.getElementById('updatedTimeLabel'),
    infoPrimary: document.getElementById('infoPrimary'),
    infoSecondary: document.getElementById('infoSecondary'),
    errorBanner: document.getElementById('errorBanner'),
    errorText: document.getElementById('errorText'),
    btnErrorRetry: document.getElementById('btnErrorRetry'),
    btnPlayPause: document.getElementById('btnPlayPause'),
    playSpinner: document.getElementById('playSpinner'),
    playIcon: document.getElementById('playIcon'),
    pauseIcon: document.getElementById('pauseIcon'),
    btnReconnect: document.getElementById('btnReconnect'),
    statusText: document.getElementById('statusText'),
    volumeCard: document.getElementById('volumeCard'),
    btnMute: document.getElementById('btnMute'),
    volOnIcon: document.getElementById('volOnIcon'),
    volOffIcon: document.getElementById('volOffIcon'),
    volumeSlider: document.getElementById('volumeSlider'),
    volumeLabel: document.getElementById('volumeLabel'),
    recentSongsCard: document.getElementById('recentSongsCard'),
    recentSongsList: document.getElementById('recentSongsList'),
    btnRefresh: document.getElementById('btnRefresh'),
    refreshIcon: document.getElementById('refreshIcon'),
    btnSchedule: document.getElementById('btnSchedule'),
    scheduleBackdrop: document.getElementById('scheduleBackdrop'),
    scheduleTitle: document.getElementById('scheduleTitle'),
    scheduleSub: document.getElementById('scheduleSub'),
    scheduleBroadcasterTabs: document.getElementById('scheduleBroadcasterTabs'),
    scheduleChannelChips: document.getElementById('scheduleChannelChips'),
    scheduleTuneBar: document.getElementById('scheduleTuneBar'),
    schedulePlayingNote: document.getElementById('schedulePlayingNote'),
    btnTuneViewedStation: document.getElementById('btnTuneViewedStation'),
    scheduleList: document.getElementById('scheduleList'),
    playlistView: document.getElementById('playlistView'),
    btnTabSchedule: document.getElementById('btnTabSchedule'),
    btnTabPlaylist: document.getElementById('btnTabPlaylist'),
    btnCloseSchedule: document.getElementById('btnCloseSchedule'),
    btnSleep: document.getElementById('btnSleep'),
    sleepBadge: document.getElementById('sleepBadge'),
    sleepBackdrop: document.getElementById('sleepBackdrop'),
    sleepStatusSub: document.getElementById('sleepStatusSub'),
    btnCloseSleep: document.getElementById('btnCloseSleep'),
    iosInstallTip: document.getElementById('iosInstallTip'),
    btnDismissTip: document.getElementById('btnDismissTip'),
  };

  let stations = [];
  let activeStation = null;
  let selectedTab = 'MBC';
  let metadata = null;
  let recentSongs = [];
  let playbackStatus = 'IDLE'; // IDLE | CONNECTING | BUFFERING | PLAYING | PAUSED | ERROR
  let hlsInstance = null;
  let lastPausedAt = 0;
  let retryCount = 0;
  let retryTimer = null;
  let wantsPlayback = false; // user intent: false as soon as playback is paused or has failed
  const MAX_AUTO_RETRIES = 5;
  let currentProxyUrl = '';
  let triedProxyFallback = false;
  let pollTimer = null;
  let sleepEndsAt = 0;
  let sleepTickTimer = null;
  let activeStreamRequestToken = 0;

  // Independent schedule & playlist browser state (never interrupts playback)
  let scheduleViewedStation = null;
  let scheduleViewedTab = 'MBC';
  let scheduleSheetMode = 'schedule'; // 'schedule' | 'playlist'
  let scheduleFetchToken = 0;
  let playlistFetchToken = 0;
  const scheduleCacheByStation = new Map(); // stationId -> { data, fetchedAt }
  const playlistCacheByStation = new Map(); // stationId -> { data, fetchedAt }
  const SCHEDULE_VIEW_CACHE_MS = 3 * 60 * 1000;
  const PLAYLIST_VIEW_CACHE_MS = 30 * 1000;

  const isIos =
    /iPad|iPhone|iPod/.test(navigator.userAgent) ||
    (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  const isStandalone =
    window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true;

  function canPlayNativeHls() {
    return Boolean(els.audio.canPlayType('application/vnd.apple.mpegurl'));
  }

  function applyAccent(color) {
    document.documentElement.style.setProperty('--accent', color);
  }

  function setStatus(status, errorMessage = null) {
    playbackStatus = status;
    const isPlaying = status === 'PLAYING';
    const isLoading = status === 'CONNECTING' || status === 'BUFFERING';

    els.onAirBadge.classList.toggle('live', isPlaying);
    els.onAirBadgeText.textContent = isPlaying ? 'ON AIR' : 'LIVE';
    els.artworkWrap.classList.toggle('playing', isPlaying);
    els.btnPlayPause.classList.toggle('playing', isPlaying);
    els.btnPlayPause.setAttribute('aria-label', isPlaying ? '일시정지' : '재생');
    els.statusText.classList.toggle('playing', isPlaying);

    els.playSpinner.classList.toggle('hidden', !isLoading);
    els.playIcon.classList.toggle('hidden', isLoading || isPlaying);
    els.pauseIcon.classList.toggle('hidden', isLoading || !isPlaying);

    const labels = {
      IDLE: '재생 버튼을 눌러 생방송 듣기',
      CONNECTING: '생방송 스트림 연결 중...',
      BUFFERING: '버퍼링 중...',
      PLAYING: '실시간 재생 중',
      PAUSED: '일시정지됨',
      ERROR: '연결 오류',
    };
    els.statusText.textContent = labels[status] || '';

    if (errorMessage) {
      els.errorText.textContent = errorMessage;
      els.errorBanner.classList.remove('hidden');
    } else if (status !== 'ERROR') {
      els.errorBanner.classList.add('hidden');
    }

    renderInfoCard();
    updateMediaSessionPlaybackState();
  }

  function renderTabsAndChips() {
    if (!activeStation) return;

    els.broadcasterTabs.innerHTML = '';
    for (const b of BROADCASTERS) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'broadcaster-tab' + (b === selectedTab ? ' selected' : '');
      btn.style.setProperty('--tab-accent', BROADCASTER_ACCENTS[b]);
      if (activeStation.broadcaster === b) {
        const dot = document.createElement('span');
        dot.className = 'active-dot';
        btn.appendChild(dot);
      }
      const label = document.createElement('span');
      label.textContent = b;
      btn.appendChild(label);
      btn.addEventListener('click', () => {
        selectedTab = b;
        renderTabsAndChips();
      });
      els.broadcasterTabs.appendChild(btn);
    }

    els.channelChips.innerHTML = '';
    const list = stations.filter((s) => s.broadcaster === selectedTab);
    for (const st of list) {
      const chip = document.createElement('button');
      chip.type = 'button';
      chip.className = 'channel-chip' + (st.id === activeStation.id ? ' active' : '');
      chip.style.setProperty('--chip-accent', st.accent);
      chip.textContent = st.shortName;
      chip.addEventListener('click', () => selectStation(st, true));
      els.channelChips.appendChild(chip);
    }
  }

  function renderStationHeader() {
    if (!activeStation) return;
    applyAccent(activeStation.accent);
    els.stationTitle.textContent = activeStation.fullName;
    els.stationSub.textContent = `${activeStation.frequency} · 광고 없음`;
    els.placeholderTitle.textContent = activeStation.fullName;
    els.placeholderFreq.textContent = activeStation.frequency;
  }

  function renderMetadata() {
    if (!activeStation) return;
    const prog = metadata?.currentProgram || null;
    const next = metadata?.nextProgram || null;

    els.programTitle.textContent = prog?.title || `${activeStation.fullName} 생방송`;
    els.programTime.textContent =
      prog?.formattedTimeRange || `${activeStation.frequency} · 편성 정보 불러오는 중`;

    if (prog?.imageUrl) {
      els.programArtwork.src = prog.imageUrl;
      els.programArtwork.alt = prog.title;
      els.programArtwork.classList.remove('hidden');
      els.artworkPlaceholder.classList.add('hidden');
    } else {
      els.programArtwork.classList.add('hidden');
      els.artworkPlaceholder.classList.remove('hidden');
    }

    if (prog) {
      els.progressTrack.classList.remove('hidden');
      els.progressFill.style.width = `${Math.round((metadata.programProgress || 0) * 100)}%`;
    } else {
      els.progressTrack.classList.add('hidden');
    }

    if (next) {
      const startDisp = next.formattedTimeRange ? next.formattedTimeRange.split('~')[0].trim() : '';
      els.nextProgramText.textContent = `${startDisp} ${next.title}`.trim();
      els.nextProgramRow.classList.remove('hidden');
    } else {
      els.nextProgramRow.classList.add('hidden');
    }

    els.updatedTimeLabel.textContent = metadata?.updatedTimeLabel
      ? `기준 ${metadata.updatedTimeLabel}`
      : '';

    renderInfoCard();
    renderRecentSongs();
    updateMediaSessionMetadata();
  }

  function renderInfoCard() {
    if (!activeStation) return;
    const isPlaying = playbackStatus === 'PLAYING';
    const song = metadata?.currentSong || null;
    const prog = metadata?.currentProgram || null;

    if (activeStation.supportsSongApi) {
      els.infoCardLabel.textContent = song && song.sourceTag ? song.sourceTag : '현재 선곡';
      els.infoIconBox.classList.toggle('active', Boolean(song));
      els.eqBars.classList.toggle('hidden', !(isPlaying && song));
      els.musicIcon.classList.toggle('hidden', isPlaying && Boolean(song));

      if (song) {
        els.infoPrimary.textContent = song.title;
        els.infoPrimary.classList.remove('muted');
        if (song.artist) {
          els.infoSecondary.textContent = song.artist;
          els.infoSecondary.classList.remove('hidden');
        } else {
          els.infoSecondary.classList.add('hidden');
        }
      } else {
        els.infoPrimary.textContent = '선곡 정보 대기 중 (진행·뉴스 시간)';
        els.infoPrimary.classList.add('muted');
        els.infoSecondary.classList.add('hidden');
      }
    } else {
      els.infoCardLabel.textContent = '방송 정보';
      els.infoIconBox.classList.add('active');
      els.eqBars.classList.toggle('hidden', !isPlaying);
      els.musicIcon.classList.toggle('hidden', isPlaying);
      const sub =
        prog?.subtitle || `${activeStation.fullName} (${activeStation.frequency}) 실시간 온에어`;
      els.infoPrimary.textContent = sub;
      els.infoPrimary.classList.remove('muted');
      els.infoSecondary.classList.add('hidden');
    }
  }

  function renderRecentSongs() {
    if (!activeStation?.supportsSongApi) {
      els.recentSongsCard.classList.add('hidden');
      return;
    }
    const song = metadata?.currentSong || null;
    const show = recentSongs.length > 1 || (recentSongs.length > 0 && !song);
    els.recentSongsCard.classList.toggle('hidden', !show);
    if (!show) return;

    els.recentSongsList.innerHTML = '';
    for (const item of recentSongs.slice(0, 6)) {
      const row = document.createElement('div');
      row.className = 'recent-item';

      const left = document.createElement('div');
      const t = document.createElement('div');
      t.className = 'recent-song-title';
      t.textContent = item.title;
      left.appendChild(t);
      if (item.artist) {
        const a = document.createElement('div');
        a.className = 'recent-song-artist';
        a.textContent = item.artist;
        left.appendChild(a);
      }
      row.appendChild(left);

      if (item.regDate && item.regDate.length >= 16) {
        const tm = document.createElement('span');
        tm.className = 'recent-song-time';
        tm.textContent = item.regDate.slice(11, 16);
        row.appendChild(tm);
      }

      els.recentSongsList.appendChild(row);
    }
  }

  function updateMediaSessionMetadata() {
    if (!('mediaSession' in navigator) || !activeStation) return;
    const prog = metadata?.currentProgram;
    const song = metadata?.currentSong;
    const title = prog?.title || activeStation.fullName;
    const artist = song
      ? `♬ ${song.artist ? `${song.title} - ${song.artist}` : song.title}`
      : `${activeStation.fullName} · ${activeStation.frequency}`;

    const artwork = [];
    if (prog?.imageUrl) {
      artwork.push({ src: prog.imageUrl, sizes: '512x512', type: 'image/jpeg' });
    }
    artwork.push({ src: '/apple-touch-icon.png', sizes: '180x180', type: 'image/png' });

    try {
      navigator.mediaSession.metadata = new MediaMetadata({
        title,
        artist,
        album: activeStation.fullName,
        artwork,
      });
    } catch {
      // Ignore browser quirks
    }
  }

  function updateMediaSessionPlaybackState() {
    if (!('mediaSession' in navigator)) return;
    try {
      navigator.mediaSession.playbackState =
        playbackStatus === 'PLAYING'
          ? 'playing'
          : playbackStatus === 'PAUSED'
            ? 'paused'
            : 'none';
    } catch {
      // Ignore
    }
  }

  function destroyHls() {
    if (hlsInstance) {
      try {
        hlsInstance.destroy();
      } catch {
        // Ignore
      }
      hlsInstance = null;
    }
  }

  // Silences and unloads the current stream so a stale source can never keep playing or be resumed
  function releaseStream() {
    destroyHls();
    els.audio.pause();
    els.audio.removeAttribute('src');
    els.audio.load();
  }

  function cancelRetry() {
    if (retryTimer) {
      clearTimeout(retryTimer);
      retryTimer = null;
    }
  }

  function failPlayback(message) {
    cancelRetry();
    retryCount = 0;
    wantsPlayback = false;
    setStatus('ERROR', message);
    releaseStream();
  }

  function retryOrFail(message) {
    if (retryCount >= MAX_AUTO_RETRIES) {
      failPlayback(message);
      return;
    }
    retryCount += 1;
    setStatus('CONNECTING');
    cancelRetry();
    retryTimer = setTimeout(() => {
      retryTimer = null;
      playFreshLive(false);
    }, retryCount * 1500);
  }

  function startAudio(token) {
    els.audio.play().catch((err) => {
      if (token !== activeStreamRequestToken || !wantsPlayback) return;
      if (err?.name === 'NotAllowedError') {
        failPlayback('재생 버튼을 한 번 더 눌러 시작해 주세요.');
      }
      // Load/decode failures also fire the audio 'error' event, which drives fallback and retries
    });
  }

  async function playFreshLive(resetRetries = true) {
    if (!activeStation) return;
    if (resetRetries) retryCount = 0;

    cancelRetry();
    wantsPlayback = true;
    const myToken = ++activeStreamRequestToken;
    const station = activeStation;
    setStatus('CONNECTING');
    releaseStream();

    let data;
    try {
      const res = await fetch(`/api/stream?id=${encodeURIComponent(station.id)}`, {
        cache: 'no-store',
      });
      data = await res.json();
      if (!res.ok || !data.streamUrl) {
        throw new Error(data.error || '스트림 주소를 불러오지 못했습니다.');
      }
    } catch {
      if (myToken !== activeStreamRequestToken || !wantsPlayback) return;
      retryOrFail(`${station.fullName} 연결에 실패했습니다. 네트워크를 확인해 주세요.`);
      return;
    }
    // Ignore if the user paused or switched station while fetching
    if (myToken !== activeStreamRequestToken || !wantsPlayback) return;

    const audio = els.audio;
    currentProxyUrl = data.proxyUrl || '';
    triedProxyFallback = false;

    if (canPlayNativeHls()) {
      // Native HLS on iOS Safari / macOS Safari — try direct URL first, auto-fallback to proxy if token is IP-bound
      audio.src = data.streamUrl;
      audio.load();
      startAudio(myToken);
    } else if (window.Hls && window.Hls.isSupported()) {
      // Desktop Chrome/Firefox/Edge via hls.js using same-origin HLS proxy to avoid CORS failures
      const hls = new window.Hls({
        lowLatencyMode: false,
        backBufferLength: 30,
        maxBufferLength: 20,
      });
      hlsInstance = hls;
      hls.loadSource(data.proxyUrl);
      hls.attachMedia(audio);
      hls.on(window.Hls.Events.MANIFEST_PARSED, () => {
        if (myToken !== activeStreamRequestToken || !wantsPlayback) return;
        startAudio(myToken);
      });
      hls.on(window.Hls.Events.ERROR, (_evt, errData) => {
        if (myToken !== activeStreamRequestToken) return;
        if (errData && errData.fatal) {
          handlePlaybackError();
        }
      });
    } else {
      audio.src = data.proxyUrl || data.streamUrl;
      audio.load();
      startAudio(myToken);
    }

    refreshMetadata(false);
  }

  function handlePlaybackError() {
    if (!wantsPlayback) {
      // Stream died while paused: drop it so the next play reconnects instead of hanging
      releaseStream();
      return;
    }
    if (canPlayNativeHls() && currentProxyUrl && !triedProxyFallback) {
      triedProxyFallback = true;
      setStatus('CONNECTING');
      els.audio.src = currentProxyUrl;
      els.audio.load();
      startAudio(activeStreamRequestToken);
      return;
    }
    retryOrFail('방송 연결이 끊어졌습니다. 재생 버튼을 눌러 다시 연결해 주세요.');
  }

  function pausePlayback() {
    wantsPlayback = false;
    cancelRetry();
    lastPausedAt = Date.now();
    els.audio.pause();
    setStatus('PAUSED');
  }

  function togglePlayPause() {
    if (playbackStatus === 'PLAYING' || playbackStatus === 'BUFFERING' || playbackStatus === 'CONNECTING') {
      pausePlayback();
      return;
    }

    const stalePause = !lastPausedAt || Date.now() - lastPausedAt > 20000;
    if (stalePause || !els.audio.src) {
      playFreshLive(true);
    } else {
      wantsPlayback = true;
      els.audio.play().catch(() => {
        if (wantsPlayback) playFreshLive(true);
      });
    }
  }

  function selectStation(station, autoPlay) {
    const isSame = activeStation && activeStation.id === station.id;
    activeStation = station;
    selectedTab = station.broadcaster;
    try {
      localStorage.setItem(STORAGE_KEY_STATION, station.id);
    } catch {
      // Ignore private browsing storage limits
    }

    if (!isSame) {
      metadata = null;
      recentSongs = [];
      renderStationHeader();
      renderTabsAndChips();
      renderMetadata();
      refreshMetadata(false);
    } else {
      renderTabsAndChips();
    }

    if (autoPlay) {
      if (!isSame || playbackStatus !== 'PLAYING') {
        playFreshLive(true);
      }
    }
  }

  async function refreshMetadata(force) {
    if (!activeStation) return;
    const targetId = activeStation.id;
    els.refreshIcon.classList.add('spin');
    try {
      const res = await fetch(
        `/api/metadata?id=${encodeURIComponent(targetId)}&force=${force ? '1' : '0'}`,
        { cache: 'no-store' }
      );
      if (!res.ok) return;
      const data = await res.json();
      if (!activeStation || activeStation.id !== targetId) return;

      metadata = data;
      if (data.currentSong) {
        const s = data.currentSong;
        recentSongs = [
          s,
          ...recentSongs.filter(
            (x) => x.logCd !== s.logCd && `${x.title}-${x.artist}` !== `${s.title}-${s.artist}`
          ),
        ].slice(0, 12);
      }
      renderMetadata();
    } catch {
      // Keep previous metadata silently
    } finally {
      els.refreshIcon.classList.remove('spin');
    }
  }

  function startMetadataPolling() {
    if (pollTimer) clearInterval(pollTimer);
    pollTimer = setInterval(() => {
      if (!document.hidden || playbackStatus === 'PLAYING') {
        refreshMetadata(false);
      }
    }, 25000);
  }

  function openScheduleSheet() {
    if (!activeStation) return;
    if (metadata && metadata.stationId === activeStation.id) {
      scheduleCacheByStation.set(activeStation.id, {
        data: metadata,
        fetchedAt: Date.now(),
      });
    }
    scheduleViewedStation = activeStation;
    scheduleViewedTab = activeStation.broadcaster;
    els.scheduleBackdrop.classList.remove('hidden');
    applyScheduleSheetMode();
    loadActiveSheetContent(activeStation);
  }

  function setScheduleSheetMode(mode) {
    if (scheduleSheetMode === mode) return;
    scheduleSheetMode = mode;
    applyScheduleSheetMode();
    if (scheduleViewedStation) {
      loadActiveSheetContent(scheduleViewedStation);
    }
  }

  function applyScheduleSheetMode() {
    const isSchedule = scheduleSheetMode === 'schedule';
    els.btnTabSchedule.classList.toggle('active', isSchedule);
    els.btnTabSchedule.setAttribute('aria-selected', String(isSchedule));
    els.btnTabPlaylist.classList.toggle('active', !isSchedule);
    els.btnTabPlaylist.setAttribute('aria-selected', String(!isSchedule));
    els.scheduleList.classList.toggle('hidden', !isSchedule);
    els.playlistView.classList.toggle('hidden', isSchedule);
  }

  function loadActiveSheetContent(station) {
    renderScheduleSelector();
    if (scheduleSheetMode === 'schedule') {
      loadAndRenderScheduleFor(station);
    } else {
      loadAndRenderPlaylistFor(station);
    }
  }

  function renderScheduleSelector() {
    if (!scheduleViewedStation || !activeStation) return;

    els.scheduleBackdrop.style.setProperty('--sch-accent', scheduleViewedStation.accent);
    els.scheduleTitle.textContent = `${scheduleViewedStation.fullName}`;
    els.scheduleSub.textContent = `${scheduleViewedStation.frequency} · 한국 표준시(KST) 기준`;

    // Broadcaster tabs inside schedule sheet
    els.scheduleBroadcasterTabs.innerHTML = '';
    for (const b of BROADCASTERS) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'broadcaster-tab' + (b === scheduleViewedTab ? ' selected' : '');
      btn.style.setProperty('--tab-accent', BROADCASTER_ACCENTS[b]);
      if (activeStation.broadcaster === b) {
        const dot = document.createElement('span');
        dot.className = 'active-dot';
        btn.appendChild(dot);
      }
      const label = document.createElement('span');
      label.textContent = b;
      btn.appendChild(label);
      btn.addEventListener('click', () => {
        if (scheduleViewedTab === b) return;
        scheduleViewedTab = b;
        const firstInTab =
          activeStation.broadcaster === b
            ? activeStation
            : stations.find((s) => s.broadcaster === b);
        if (firstInTab) {
          scheduleViewedStation = firstInTab;
          loadActiveSheetContent(firstInTab);
        }
      });
      els.scheduleBroadcasterTabs.appendChild(btn);
    }

    // Channel chips inside schedule sheet
    els.scheduleChannelChips.innerHTML = '';
    const list = stations.filter((s) => s.broadcaster === scheduleViewedTab);
    for (const st of list) {
      const chip = document.createElement('button');
      chip.type = 'button';
      chip.className = 'channel-chip' + (st.id === scheduleViewedStation.id ? ' active' : '');
      chip.style.setProperty('--chip-accent', st.accent);
      chip.textContent = st.shortName;
      chip.addEventListener('click', () => {
        if (scheduleViewedStation && scheduleViewedStation.id === st.id) return;
        scheduleViewedStation = st;
        loadActiveSheetContent(st);
      });
      els.scheduleChannelChips.appendChild(chip);
    }

    // Show tune-in bar when browsing a different station than currently playing
    const isDifferent = scheduleViewedStation.id !== activeStation.id;
    els.scheduleTuneBar.classList.toggle('hidden', !isDifferent);
    if (isDifferent) {
      const playingPrefix = playbackStatus === 'PLAYING' ? '재생 중' : '선택 중';
      els.schedulePlayingNote.textContent = `${playingPrefix}: ${activeStation.fullName}`;
      els.btnTuneViewedStation.textContent = `${scheduleViewedStation.shortName} 듣기`;
    }
  }

  function renderScheduleItems(data) {
    els.scheduleList.innerHTML = '';
    const list = data?.todaySchedule || [];
    const cur = data?.currentProgram || null;

    if (list.length === 0) {
      const empty = document.createElement('p');
      empty.className = 'schedule-loading';
      empty.textContent = '이 채널의 일간 편성표가 제공되지 않거나 불러오는 중입니다.';
      els.scheduleList.appendChild(empty);
      return;
    }

    let currentRowEl = null;
    for (const item of list) {
      const isCurrent = cur && item.startTime === cur.startTime && item.title === cur.title;
      const row = document.createElement('div');
      row.className = 'schedule-row' + (isCurrent ? ' current' : '');

      const time = document.createElement('div');
      time.className = 'sch-time';
      time.textContent = item.formattedTimeRange ? item.formattedTimeRange.split('~')[0].trim() : '';

      const body = document.createElement('div');
      body.className = 'sch-body';
      const title = document.createElement('div');
      title.className = 'sch-title';
      title.textContent = item.title;
      const range = document.createElement('div');
      range.className = 'sch-range';
      range.textContent = item.formattedTimeRange || '';
      body.appendChild(title);
      body.appendChild(range);

      row.appendChild(time);
      row.appendChild(body);

      if (isCurrent) {
        const badge = document.createElement('span');
        badge.className = 'sch-badge';
        badge.textContent = '방송 중';
        row.appendChild(badge);
        currentRowEl = row;
      }

      els.scheduleList.appendChild(row);
    }

    if (currentRowEl) {
      requestAnimationFrame(() => {
        currentRowEl.scrollIntoView({ block: 'center', behavior: 'instant' });
      });
    }
  }

  async function loadAndRenderScheduleFor(station) {
    const cached = scheduleCacheByStation.get(station.id);
    if (cached && Date.now() - cached.fetchedAt < SCHEDULE_VIEW_CACHE_MS) {
      renderScheduleItems(cached.data);
      return;
    }

    const token = ++scheduleFetchToken;
    els.scheduleList.innerHTML = '<p class="schedule-loading">편성표를 불러오는 중...</p>';

    try {
      const res = await fetch(`/api/metadata?id=${encodeURIComponent(station.id)}&force=0`, {
        cache: 'no-store',
      });
      if (!res.ok) throw new Error('HTTP ' + res.status);
      const data = await res.json();
      scheduleCacheByStation.set(station.id, { data, fetchedAt: Date.now() });
      if (token !== scheduleFetchToken) return;
      renderScheduleItems(data);
    } catch {
      if (token !== scheduleFetchToken) return;
      els.scheduleList.innerHTML =
        '<p class="schedule-loading">편성표를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.</p>';
    }
  }

  function renderPlaylistItems(data) {
    els.playlistView.innerHTML = '';

    const metaBar = document.createElement('div');
    metaBar.className = 'playlist-meta-bar';
    const progEl = document.createElement('span');
    progEl.className = 'playlist-meta-prog';
    progEl.textContent = data?.programTitle || '';
    const dateEl = document.createElement('span');
    dateEl.className = 'playlist-meta-date';
    dateEl.textContent = data?.dateLabel || '';
    metaBar.appendChild(progEl);
    metaBar.appendChild(dateEl);
    els.playlistView.appendChild(metaBar);

    if (data?.notice) {
      const noticeEl = document.createElement('div');
      noticeEl.className = 'playlist-notice';
      noticeEl.textContent = data.notice;
      els.playlistView.appendChild(noticeEl);
    }

    if (data?.sourceUrl) {
      const linkEl = document.createElement('a');
      linkEl.className = 'playlist-source-link';
      linkEl.href = data.sourceUrl;
      linkEl.target = '_blank';
      linkEl.rel = 'noopener noreferrer';
      linkEl.textContent = '공식 선곡표 원문 보기 ↗';
      els.playlistView.appendChild(linkEl);
    }

    if (data?.currentSong) {
      const nowCard = document.createElement('div');
      nowCard.className = 'playlist-now-card';

      const badge = document.createElement('span');
      badge.className = 'playlist-now-badge';
      badge.textContent = data.isRealtime ? '현재/최근 곡' : '선곡';

      const body = document.createElement('div');
      body.className = 'playlist-song-body';
      const t = document.createElement('div');
      t.className = 'playlist-song-title';
      t.textContent = data.currentSong.title;
      body.appendChild(t);
      if (data.currentSong.artist) {
        const a = document.createElement('div');
        a.className = 'playlist-song-artist';
        a.textContent = data.currentSong.artist;
        body.appendChild(a);
      }

      nowCard.appendChild(badge);
      nowCard.appendChild(body);
      if (data.currentSong.time) {
        const tm = document.createElement('span');
        tm.className = 'recent-song-time';
        tm.textContent = data.currentSong.time;
        nowCard.appendChild(tm);
      }
      els.playlistView.appendChild(nowCard);
    }

    const items = Array.isArray(data?.items) ? data.items : [];
    if (items.length === 0) {
      const empty = document.createElement('p');
      empty.className = 'schedule-loading';
      empty.textContent = data?.note || '등록된 선곡표가 없습니다.';
      els.playlistView.appendChild(empty);
      return;
    }

    for (const song of items) {
      const row = document.createElement('div');
      row.className = 'playlist-song-row';

      const time = document.createElement('div');
      time.className = 'playlist-song-time';
      time.textContent = song.time || (song.order ? `#${song.order}` : '♬');

      const body = document.createElement('div');
      body.className = 'playlist-song-body';
      const title = document.createElement('div');
      title.className = 'playlist-song-title';
      title.textContent = song.title;
      body.appendChild(title);
      if (song.artist) {
        const artist = document.createElement('div');
        artist.className = 'playlist-song-artist';
        artist.textContent = song.artist;
        body.appendChild(artist);
      }

      row.appendChild(time);
      row.appendChild(body);
      els.playlistView.appendChild(row);
    }
  }

  async function loadAndRenderPlaylistFor(station) {
    const cached = playlistCacheByStation.get(station.id);
    if (cached && Date.now() - cached.fetchedAt < PLAYLIST_VIEW_CACHE_MS) {
      renderPlaylistItems(cached.data);
      return;
    }

    const token = ++playlistFetchToken;
    els.playlistView.innerHTML = '<p class="schedule-loading">선곡표를 불러오는 중...</p>';

    try {
      const res = await fetch(`/api/playlist?id=${encodeURIComponent(station.id)}&force=0`, {
        cache: 'no-store',
      });
      if (!res.ok) throw new Error('HTTP ' + res.status);
      const data = await res.json();
      playlistCacheByStation.set(station.id, { data, fetchedAt: Date.now() });
      if (token !== playlistFetchToken) return;
      renderPlaylistItems(data);
    } catch {
      if (token !== playlistFetchToken) return;
      els.playlistView.innerHTML =
        '<p class="schedule-loading">선곡표를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.</p>';
    }
  }

  function setSleepTimer(minutes) {
    if (sleepTickTimer) {
      clearInterval(sleepTickTimer);
      sleepTickTimer = null;
    }

    if (!minutes || minutes <= 0) {
      sleepEndsAt = 0;
      els.sleepBadge.classList.add('hidden');
      els.sleepStatusSub.textContent = '설정한 시간이 지나면 자동으로 재생을 멈춥니다';
      updateSleepOptionHighlight(0);
      return;
    }

    sleepEndsAt = Date.now() + minutes * 60 * 1000;
    updateSleepOptionHighlight(minutes);
    tickSleepTimer();
    sleepTickTimer = setInterval(tickSleepTimer, 5000);
  }

  function tickSleepTimer() {
    if (!sleepEndsAt) return;
    const remainingMs = sleepEndsAt - Date.now();
    if (remainingMs <= 0) {
      setSleepTimer(0);
      pausePlayback();
      return;
    }
    const mins = Math.ceil(remainingMs / 60000);
    els.sleepBadge.textContent = `${mins}m`;
    els.sleepBadge.classList.remove('hidden');
    els.sleepStatusSub.textContent = `약 ${mins}분 후 재생이 자동으로 중지됩니다`;
  }

  function updateSleepOptionHighlight(selectedMins) {
    document.querySelectorAll('.sleep-opt').forEach((btn) => {
      const m = Number(btn.getAttribute('data-minutes'));
      btn.classList.toggle('active', m === selectedMins);
    });
  }

  function bindEvents() {
    els.programArtwork.addEventListener('error', () => {
      els.programArtwork.classList.add('hidden');
      els.artworkPlaceholder.classList.remove('hidden');
    });

    els.audio.addEventListener('playing', () => {
      if (els.audio.paused) return;
      wantsPlayback = true; // e.g. iOS resuming by itself after a phone call
      retryCount = 0;
      setStatus('PLAYING');
    });
    els.audio.addEventListener('waiting', () => {
      if (!els.audio.paused) setStatus('BUFFERING');
    });
    els.audio.addEventListener('pause', () => {
      if (playbackStatus !== 'CONNECTING' && playbackStatus !== 'ERROR') {
        wantsPlayback = false;
        setStatus('PAUSED');
      }
    });
    els.audio.addEventListener('ended', () => {
      if (!els.audio.paused) handlePlaybackError();
    });
    els.audio.addEventListener('error', () => {
      if (playbackStatus !== 'IDLE') handlePlaybackError();
    });

    els.btnPlayPause.addEventListener('click', togglePlayPause);
    els.btnReconnect.addEventListener('click', () => playFreshLive(true));
    els.btnErrorRetry.addEventListener('click', () => playFreshLive(true));
    els.btnRefresh.addEventListener('click', () => refreshMetadata(true));

    els.btnSchedule.addEventListener('click', openScheduleSheet);
    els.btnTabSchedule.addEventListener('click', () => setScheduleSheetMode('schedule'));
    els.btnTabPlaylist.addEventListener('click', () => setScheduleSheetMode('playlist'));
    els.btnCloseSchedule.addEventListener('click', () => els.scheduleBackdrop.classList.add('hidden'));
    els.scheduleBackdrop.addEventListener('click', (e) => {
      if (e.target === els.scheduleBackdrop) els.scheduleBackdrop.classList.add('hidden');
    });
    els.btnTuneViewedStation.addEventListener('click', () => {
      if (scheduleViewedStation) {
        selectStation(scheduleViewedStation, true);
      }
      els.scheduleBackdrop.classList.add('hidden');
    });

    els.btnSleep.addEventListener('click', () => els.sleepBackdrop.classList.remove('hidden'));
    els.btnCloseSleep.addEventListener('click', () => els.sleepBackdrop.classList.add('hidden'));
    els.sleepBackdrop.addEventListener('click', (e) => {
      if (e.target === els.sleepBackdrop) els.sleepBackdrop.classList.add('hidden');
    });
    document.querySelectorAll('.sleep-opt').forEach((btn) => {
      btn.addEventListener('click', () => {
        setSleepTimer(Number(btn.getAttribute('data-minutes')));
        els.sleepBackdrop.classList.add('hidden');
      });
    });

    // iOS Safari ignores programmatic audio.volume changes (controlled via hardware buttons)
    if (isIos) {
      els.volumeCard.classList.add('hidden');
    } else {
      const updateVolUi = (val) => {
        const clamped = Math.max(0, Math.min(100, Number(val)));
        els.audio.volume = clamped / 100;
        els.volumeSlider.value = String(clamped);
        els.volumeLabel.textContent = `${clamped}%`;
        els.volOnIcon.classList.toggle('hidden', clamped === 0);
        els.volOffIcon.classList.toggle('hidden', clamped > 0);
      };
      els.volumeSlider.addEventListener('input', (e) => updateVolUi(e.target.value));
      els.btnMute.addEventListener('click', () => {
        updateVolUi(Number(els.volumeSlider.value) > 0 ? 0 : 80);
      });
    }

    // Show gentle Add-to-Home-Screen tip on iOS Safari browser only
    if (isIos && !isStandalone) {
      let dismissed = false;
      try {
        dismissed = localStorage.getItem(STORAGE_KEY_TIP_DISMISSED) === '1';
      } catch {
        dismissed = false;
      }
      if (!dismissed) {
        els.iosInstallTip.classList.remove('hidden');
      }
    }
    els.btnDismissTip.addEventListener('click', () => {
      els.iosInstallTip.classList.add('hidden');
      try {
        localStorage.setItem(STORAGE_KEY_TIP_DISMISSED, '1');
      } catch {
        // Ignore
      }
    });

    // Lock screen & AirPods controls via Media Session API
    if ('mediaSession' in navigator) {
      try {
        navigator.mediaSession.setActionHandler('play', () => {
          if (playbackStatus !== 'PLAYING') togglePlayPause();
        });
        navigator.mediaSession.setActionHandler('pause', () => pausePlayback());
        navigator.mediaSession.setActionHandler('stop', () => pausePlayback());
      } catch {
        // Ignore unsupported handlers
      }
    }
  }

  async function init() {
    bindEvents();

    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.register('/sw.js').catch(() => {});
    }

    try {
      const res = await fetch('/api/stations');
      const data = await res.json();
      stations = data.stations || [];
    } catch {
      stations = [];
    }

    if (stations.length === 0) {
      setStatus('ERROR', '채널 목록을 불러오지 못했습니다. 새로고침해 주세요.');
      return;
    }

    let savedId = null;
    try {
      savedId = localStorage.getItem(STORAGE_KEY_STATION);
    } catch {
      savedId = null;
    }
    const initial = stations.find((s) => s.id === savedId) || stations[0];
    selectStation(initial, false);
    startMetadataPolling();
  }

  init();
})();
