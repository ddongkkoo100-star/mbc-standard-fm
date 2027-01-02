self.addEventListener('install', (event) => {
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(self.clients.claim());
});

self.addEventListener('fetch', (event) => {
  // Always bypass cache for live APIs and HLS streams
  if (event.request.url.includes('/api/') || event.request.url.includes('.m3u8')) {
    return;
  }
});
