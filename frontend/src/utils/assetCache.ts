/**
 * Persistent browser-side cache (IndexedDB + in-memory ObjectURL map) for
 * book covers, custom fonts, and extracted Monet colors.
 *
 * Works identically over both HTTP and HTTPS (no SecureContext requirement),
 * eliminating redundant network requests across tab switches and page reloads.
 */

const DB_NAME = 'legado-local-cache'
const DB_VERSION = 1
const BLOB_STORE = 'blobs'
const MAX_COVER_ENTRIES = 250
const COVER_TTL_MS = 30 * 24 * 60 * 60 * 1000 // 30 days
const FONT_TTL_MS = 90 * 24 * 60 * 60 * 1000 // 90 days

interface CachedBlobRecord {
  key: string
  category: 'cover' | 'font'
  blob: Blob
  size: number
  updatedAt: number
}

const memoryObjectUrls = new Map<string, string>()
const inflightRequests = new Map<string, Promise<string | null>>()
const failedUrls = new Set<string>()

let dbPromise: Promise<IDBDatabase | null> | null = null

function openDb(): Promise<IDBDatabase | null> {
  if (dbPromise) return dbPromise
  if (typeof indexedDB === 'undefined') {
    dbPromise = Promise.resolve(null)
    return dbPromise
  }
  dbPromise = new Promise(resolve => {
    try {
      const req = indexedDB.open(DB_NAME, DB_VERSION)
      req.onupgradeneeded = () => {
        const db = req.result
        if (!db.objectStoreNames.contains(BLOB_STORE)) {
          const store = db.createObjectStore(BLOB_STORE, { keyPath: 'key' })
          store.createIndex('category', 'category', { unique: false })
          store.createIndex('updatedAt', 'updatedAt', { unique: false })
        }
      }
      req.onsuccess = () => resolve(req.result)
      req.onerror = () => resolve(null)
    } catch {
      resolve(null)
    }
  })
  return dbPromise
}

async function idbGet(key: string): Promise<CachedBlobRecord | null> {
  const db = await openDb()
  if (!db) return null
  return new Promise(resolve => {
    try {
      const tx = db.transaction(BLOB_STORE, 'readonly')
      const req = tx.objectStore(BLOB_STORE).get(key)
      req.onsuccess = () => resolve((req.result as CachedBlobRecord | undefined) || null)
      req.onerror = () => resolve(null)
    } catch {
      resolve(null)
    }
  })
}

async function idbPut(record: CachedBlobRecord): Promise<void> {
  const db = await openDb()
  if (!db) return
  await new Promise<void>(resolve => {
    try {
      const tx = db.transaction(BLOB_STORE, 'readwrite')
      tx.objectStore(BLOB_STORE).put(record)
      tx.oncomplete = () => resolve()
      tx.onerror = () => resolve()
    } catch {
      resolve()
    }
  })
}

async function pruneOldCovers() {
  const db = await openDb()
  if (!db) return
  await new Promise<void>(resolve => {
    try {
      const tx = db.transaction(BLOB_STORE, 'readwrite')
      const store = tx.objectStore(BLOB_STORE)
      const req = store.index('category').getAll('cover')
      req.onsuccess = () => {
        const list = (req.result as CachedBlobRecord[]) || []
        if (list.length > MAX_COVER_ENTRIES) {
          list.sort((a, b) => a.updatedAt - b.updatedAt)
          const excess = list.slice(0, list.length - MAX_COVER_ENTRIES)
          for (const item of excess) {
            store.delete(item.key)
          }
        }
      }
      tx.oncomplete = () => resolve()
      tx.onerror = () => resolve()
    } catch {
      resolve()
    }
  })
}

/** Synchronous zero-latency memory lookup so rendered covers never flicker. */
export function peekCachedAssetUrl(category: 'cover' | 'font', rawUrl: string): string | null {
  if (!rawUrl) return null
  return memoryObjectUrls.get(`${category}:${rawUrl}`) || null
}

/**
 * Resolves a binary asset (cover image or custom font) from:
 * 1) In-memory ObjectURL map (0ms)
 * 2) IndexedDB persistent blob store (<3ms, survives refresh/restart)
 * 3) Single deduplicated HTTP fetch (stores into IndexedDB for future visits)
 */
export async function getCachedAssetUrl(
  category: 'cover' | 'font',
  rawUrl: string,
): Promise<string | null> {
  if (!rawUrl) return null
  const key = `${category}:${rawUrl}`

  const mem = memoryObjectUrls.get(key)
  if (mem) return mem

  if (failedUrls.has(key)) return null

  const inflight = inflightRequests.get(key)
  if (inflight) return inflight

  const ttl = category === 'font' ? FONT_TTL_MS : COVER_TTL_MS

  const job = (async (): Promise<string | null> => {
    // 1. Check IndexedDB
    const cached = await idbGet(key)
    if (cached && cached.blob && Date.now() - cached.updatedAt < ttl) {
      const objUrl = URL.createObjectURL(cached.blob)
      memoryObjectUrls.set(key, objUrl)
      return objUrl
    }

    // 2. Fetch once from server
    try {
      const res = await fetch(rawUrl, { credentials: 'include' })
      if (!res.ok) {
        if (res.status === 404) failedUrls.add(key)
        return null
      }
      const blob = await res.blob()
      if (!blob || blob.size === 0) return null
      const objUrl = URL.createObjectURL(blob)
      memoryObjectUrls.set(key, objUrl)
      await idbPut({
        key,
        category,
        blob,
        size: blob.size,
        updatedAt: Date.now(),
      })
      if (category === 'cover') {
        void pruneOldCovers()
      }
      return objUrl
    } catch {
      return null
    }
  })().finally(() => {
    inflightRequests.delete(key)
  })

  inflightRequests.set(key, job)
  return job
}

export interface LocalCacheStats {
  coverCount: number
  fontCount: number
  totalBytes: number
}

export async function getLocalCacheStats(): Promise<LocalCacheStats> {
  const db = await openDb()
  if (!db) return { coverCount: 0, fontCount: 0, totalBytes: 0 }
  return new Promise(resolve => {
    try {
      const tx = db.transaction(BLOB_STORE, 'readonly')
      const req = tx.objectStore(BLOB_STORE).getAll()
      req.onsuccess = () => {
        const items = (req.result as CachedBlobRecord[]) || []
        let coverCount = 0
        let fontCount = 0
        let totalBytes = 0
        for (const item of items) {
          if (item.category === 'cover') coverCount++
          else if (item.category === 'font') fontCount++
          totalBytes += item.size || item.blob?.size || 0
        }
        resolve({ coverCount, fontCount, totalBytes })
      }
      req.onerror = () => resolve({ coverCount: 0, fontCount: 0, totalBytes: 0 })
    } catch {
      resolve({ coverCount: 0, fontCount: 0, totalBytes: 0 })
    }
  })
}

export async function clearLocalAssetCache(): Promise<void> {
  for (const objUrl of memoryObjectUrls.values()) {
    try {
      URL.revokeObjectURL(objUrl)
    } catch {
      // ignore
    }
  }
  memoryObjectUrls.clear()
  failedUrls.clear()

  const db = await openDb()
  if (db) {
    await new Promise<void>(resolve => {
      try {
        const tx = db.transaction(BLOB_STORE, 'readwrite')
        tx.objectStore(BLOB_STORE).clear()
        tx.oncomplete = () => resolve()
        tx.onerror = () => resolve()
      } catch {
        resolve()
      }
    })
  }

  // Also clear SWR JSON caches & Monet color cache
  const keysToClear = [
    'legado_monet_color_cache',
    'legado_shelf_cache',
    'legado_groups_cache',
    'legado_home_dashboard_cache',
    'legado_custom_fonts_cache',
  ]
  for (const k of keysToClear) {
    try {
      localStorage.removeItem(k)
    } catch {
      // ignore
    }
  }

  // Clear Service Worker Cache Storage if active
  if (typeof caches !== 'undefined') {
    try {
      const names = await caches.keys()
      await Promise.all(
        names.filter(n => n.startsWith('legado-')).map(n => caches.delete(n)),
      )
    } catch {
      // ignore
    }
  }
}

/**
 * Registers a Cache-First Service Worker on Secure Contexts (HTTPS / localhost)
 * to cache immutable font slices (.woff2), static assets, and covers in Cache Storage.
 */
export function registerAssetServiceWorker() {
  if (
    typeof window === 'undefined' ||
    !window.isSecureContext ||
    !('serviceWorker' in navigator)
  ) {
    return
  }
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('/sw.js').catch(() => {})
  })
}
