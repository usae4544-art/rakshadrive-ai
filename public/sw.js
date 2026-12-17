const CACHE_NAME = 'rakshadrive-ai-v2.1';
const ASSETS = [
  './',
  './index.html',
  './css/styles.css',
  './assets/logo-96.png',
  './assets/icon-192.png',
  './js/app.js',
  './js/audio.js',
  './js/config.js',
  './js/detectors.js',
  './js/dispatcher.js',
  './js/geo-places.js',
  './js/i18n.js',
  './js/state-machine.js',
  './manifest.webmanifest',
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(ASSETS)).catch(() => {})
  );
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    )
  );
  self.clients.claim();
});

self.addEventListener('fetch', (event) => {
  if (event.request.method !== 'GET') return;
  const url = new URL(event.request.url);
  if (url.origin !== self.location.origin) return;
  event.respondWith(
    caches.match(event.request).then((cached) => cached || fetch(event.request))
  );
});
