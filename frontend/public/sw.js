/* Service Worker: Cache-First for immutable assets/fonts/covers + Network-First SPA shell fallback for offline reading */
const CACHE_NAME = 'legado-static-v2'

self.addEventListener('install', () => {
  self.skipWaiting()
})

self.addEventListener('activate', event => {
  event.waitUntil(
    caches.keys().then(keys =>
      Promise.all(
        keys.filter(k => k.startsWith('legado-') && k !== CACHE_NAME).map(k => caches.delete(k)),
      ),
    ).then(() => self.clients.claim()),
  )
})

function isCacheableStaticRequest(url) {
  const path = url.pathname
  if (path.startsWith('/assets/')) return true
  if (path.startsWith('/fonts/')) return true
  if (path === '/cover' || path === '/image') return true
  if (/\.(woff2|woff|ttf|otf|png|jpg|jpeg|webp|svg|ico)$/i.test(path)) return true
  return false
}

self.addEventListener('fetch', event => {
  const req = event.request
  if (req.method !== 'GET') return
  const url = new URL(req.url)
  if (url.origin !== self.location.origin) return

  // Network-First SPA shell fallback so users can reopen & read browser-cached books offline
  if (req.mode === 'navigate' && !url.pathname.startsWith('/api/') && !url.pathname.startsWith('/dav')) {
    event.respondWith(
      caches.open(CACHE_NAME).then(async cache => {
        try {
          const res = await fetch(req)
          if (res && res.ok) {
            cache.put('/', res.clone()).catch(() => {})
          }
          return res
        } catch {
          const cachedShell = (await cache.match(req)) || (await cache.match('/'))
          if (cachedShell) return cachedShell
          throw new Error('Offline and no cached shell available')
        }
      }),
    )
    return
  }

  if (!isCacheableStaticRequest(url)) return

  event.respondWith(
    caches.open(CACHE_NAME).then(async cache => {
      const cached = await cache.match(req)
      if (cached) return cached
      const res = await fetch(req)
      if (res && res.ok) {
        cache.put(req, res.clone()).catch(() => {})
      }
      return res
    }),
  )
})
