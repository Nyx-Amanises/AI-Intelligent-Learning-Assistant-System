const CACHE_VERSION = 'xingyue-pwa-v3'
const SHELL_CACHE = `${CACHE_VERSION}-shell`
const ASSET_CACHE = `${CACHE_VERSION}-assets`
const SHELL_URLS = [
  '/',
  '/index.html',
  '/offline.html',
  '/manifest.webmanifest?v=xingyue2',
  '/favicon.png?v=xingyue2',
  '/icons/icon-192.png?v=xingyue2',
  '/icons/icon-512.png?v=xingyue2',
  '/icons/apple-touch-icon.png?v=xingyue2'
]

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches
      .open(SHELL_CACHE)
      .then((cache) =>
        Promise.allSettled(
          SHELL_URLS.map((url) =>
            cache.add(new Request(url, { cache: 'reload' })).catch(() => undefined)
          )
        )
      )
      .then(() => self.skipWaiting())
  )
})

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(
          keys
            .filter(
              (key) =>
                (key.startsWith('zhixu-pwa-') || key.startsWith('xingyue-pwa-')) &&
                key !== SHELL_CACHE &&
                key !== ASSET_CACHE
            )
            .map((key) => caches.delete(key))
        )
      )
      .then(() => self.clients.claim())
  )
})

self.addEventListener('message', (event) => {
  if (event.data && event.data.type === 'SKIP_WAITING') {
    self.skipWaiting()
  }
})

const isSameOrigin = (url) => url.origin === self.location.origin
const isStaticAsset = (pathname) =>
  pathname.startsWith('/assets/') ||
  pathname.startsWith('/icons/') ||
  pathname === '/favicon.png'

self.addEventListener('fetch', (event) => {
  const { request } = event
  if (request.method !== 'GET') return

  const url = new URL(request.url)
  if (!isSameOrigin(url)) return

  // Never intercept API calls, SSE streams, or large open-book PDFs.
  if (url.pathname.startsWith('/api/') || url.pathname.startsWith('/open-books/')) return

  // Manifest: network-first so updated PWA icons/shortcuts propagate promptly.
  if (url.pathname === '/manifest.webmanifest') {
    event.respondWith(
      fetch(request)
        .then((response) => {
          if (response && response.ok && response.type === 'basic') {
            const copy = response.clone()
            caches.open(SHELL_CACHE).then((cache) => cache.put(request, copy)).catch(() => undefined)
          }
          return response
        })
        .catch(() => caches.match(request))
    )
    return
  }

  // App shell navigation: network-first, fallback to cached index.html, then offline.html.
  if (request.mode === 'navigate') {
    event.respondWith(
      fetch(request)
        .then((response) => {
          if (response && response.ok && response.type === 'basic') {
            const copy = response.clone()
            caches.open(SHELL_CACHE).then((cache) => cache.put('/index.html', copy)).catch(() => undefined)
          }
          return response
        })
        .catch(async () => {
          const shell = await caches.match('/index.html')
          if (shell) return shell
          const offline = await caches.match('/offline.html')
          return offline || new Response('Offline', { status: 503, headers: { 'Content-Type': 'text/plain; charset=utf-8' } })
        })
    )
    return
  }

  // Hashed Vite assets & icons: stale-while-revalidate.
  if (isStaticAsset(url.pathname)) {
    event.respondWith(
      caches.open(ASSET_CACHE).then(async (cache) => {
        const cached = await cache.match(request)
        const networkPromise = fetch(request)
          .then((response) => {
            if (response && response.ok && response.type === 'basic') {
              cache.put(request, response.clone()).catch(() => undefined)
            }
            return response
          })
          .catch(() => cached)
        return cached || networkPromise
      })
    )
  }
})
