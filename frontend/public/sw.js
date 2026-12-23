// Keeps a copy of the app itself, so it opens for capturing when the PC cannot be reached.
// Notes are never cached: /api always goes to the network. So does music, which is large.
const CACHE = 'app'
const WAIT_MS = 4000

async function saveApp(response) {
  const html = await response.clone().text()
  const files = [...html.matchAll(/(?:src|href)="(\/[^"]+)"/g)].map((m) => m[1])
  const cache = await caches.open(CACHE)
  // Files first, page last: a saved page always has everything it needs.
  const save = async (file) => { if (!(await cache.match(file))) await cache.add(file) }
  for (const file of files) await save(file)
  for (const file of files.filter((f) => f.endsWith('.css'))) {
    const css = await (await cache.match(file)).text()
    for (const [, font] of css.matchAll(/url\((\/[^)]+-(?:latin|latin-ext|vietnamese)-[^)]+\.woff2)\)/g)) {
      await save(font)
      files.push(font)
    }
  }
  await cache.put('/', response)
  for (const request of await cache.keys()) {
    const { pathname } = new URL(request.url)
    if (pathname !== '/' && !files.includes(pathname)) await cache.delete(request)
  }
}

async function openPage(event) {
  const saved = await caches.match('/')
  try {
    const response = await fetch(event.request, saved && { signal: AbortSignal.timeout(WAIT_MS) })
    if (response.ok) {
      event.waitUntil(saveApp(response.clone()).catch(() => {}))
      return response
    }
    return saved ?? response
  } catch (error) {
    if (saved) return saved
    throw error
  }
}

self.addEventListener('install', (event) => {
  self.skipWaiting()
  event.waitUntil(fetch('/', { cache: 'no-cache' }).then((r) => {
    if (!r.ok) throw new Error(`App page returned ${r.status}`)
    return saveApp(r)
  }))
})
self.addEventListener('activate', (event) => event.waitUntil(self.clients.claim()))
// The message itself is empty, so that nothing private passes through Apple or Google.
self.addEventListener('push', (event) => event.waitUntil(self.registration.showNotification('New feedback', {
  body: 'Open the app to read it.', icon: '/icon-180.png', tag: 'feedback', renotify: true,
})))
self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  event.waitUntil(self.clients.openWindow('/account'))
})
self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url)
  if (event.request.method !== 'GET' || url.origin !== location.origin) return
  if (/^\/(api|actuator|music)\//.test(url.pathname)) return
  if (event.request.mode === 'navigate') event.respondWith(openPage(event))
  else event.respondWith(caches.match(event.request).then((saved) => saved ?? fetch(event.request)))
})
