// ============================================================
// Service worker — Horaires des Prières
// Garde tous les fichiers du site sur l'appareil pour fonctionner hors ligne.
// Pour publier une mise à jour, il suffit de remplacer les fichiers sur GitHub :
// la nouvelle version est téléchargée en arrière-plan et utilisée à l'ouverture suivante.
// Changer CACHE_VERSION force un rechargement complet de tous les fichiers.
// ============================================================
const CACHE_VERSION = 'v7';
const CACHE = 'prieres-' + CACHE_VERSION;
const FONTS_CACHE = 'prieres-polices';

const FILES = [
  './',
  './index.html',
  './communes.js',
  './adhan.mp3',
  './manifest.webmanifest',
  './icons/icon-192.png',
  './icons/icon-512.png',
  './icons/icon-maskable-512.png',
  './icons/apple-touch-icon.png'
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE)
      .then((cache) => cache.addAll(FILES.map((u) => new Request(u, { cache: 'reload' }))))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys
        .filter((k) => k.startsWith('prieres-') && k !== CACHE && k !== FONTS_CACHE)
        .map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

// Réponse partielle (206) pour la lecture audio, qui demande le fichier par morceaux
async function rangeResponse(request, response) {
  const blob = await response.blob();
  const m = /bytes=(\d*)-(\d*)/.exec(request.headers.get('range') || '');
  const size = blob.size;
  let start = m && m[1] ? parseInt(m[1], 10) : 0;
  let end = m && m[2] ? parseInt(m[2], 10) : size - 1;
  if (m && !m[1] && m[2]) { start = Math.max(0, size - parseInt(m[2], 10)); end = size - 1; }
  end = Math.min(end, size - 1);
  if (start >= size || start > end) {
    return new Response(null, { status: 416, headers: { 'Content-Range': `bytes */${size}` } });
  }
  return new Response(blob.slice(start, end + 1), {
    status: 206,
    headers: {
      'Content-Type': response.headers.get('Content-Type') || 'audio/mpeg',
      'Content-Range': `bytes ${start}-${end}/${size}`,
      'Content-Length': String(end - start + 1),
      'Accept-Ranges': 'bytes'
    }
  });
}

// Fichiers du site : réponse immédiate depuis l'appareil, mise à jour discrète en arrière-plan
async function fromCacheThenUpdate(event) {
  const request = event.request;
  const cache = await caches.open(CACHE);
  const isPage = request.mode === 'navigate';
  const key = isPage ? './index.html' : request;
  const cached = await cache.match(key, { ignoreSearch: isPage });

  const network = fetch(request.headers.has('range') ? request.url : request)
    .then((res) => {
      if (res && res.ok && res.status === 200) cache.put(key, res.clone());
      return res;
    })
    .catch(() => null);

  if (cached) {
    event.waitUntil(network);
    return request.headers.has('range') ? rangeResponse(request, cached.clone()) : cached;
  }
  const res = await network;
  if (res) {
    if (request.headers.has('range') && res.status === 200) return rangeResponse(request, res.clone());
    return res;
  }
  if (isPage) {
    const fallback = await cache.match('./index.html');
    if (fallback) return fallback;
  }
  return new Response('Hors ligne', { status: 503, statusText: 'Hors ligne' });
}

// Polices Google : gardées après la première visite en ligne
async function fonts(request) {
  const cache = await caches.open(FONTS_CACHE);
  const cached = await cache.match(request);
  if (cached) return cached;
  try {
    const res = await fetch(request);
    if (res && (res.ok || res.type === 'opaque')) cache.put(request, res.clone());
    return res;
  } catch (e) {
    return new Response('', { status: 503 });
  }
}

self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);

  if (url.origin === self.location.origin) {
    event.respondWith(fromCacheThenUpdate(event));
  } else if (url.hostname === 'fonts.googleapis.com' || url.hostname === 'fonts.gstatic.com') {
    event.respondWith(fonts(request));
  }
  // Autres sites (ex. nom de la ville via la position) : réseau normal
});
