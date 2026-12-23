/**
 * Persistent browser-local IndexedDB storage for book catalogs and chapter contents.
 *
 * Keeps a full or partial local copy of books directly inside the browser so:
 * - Re-opening chapters, jumping via TOC, or reloading the page takes ~1-3ms with zero network round-trips.
 * - Reading continues seamlessly even when offline / on spotty mobile networks.
 * - Reading progress generated offline is queued in localStorage and flushed once back online.
 */
import type {
  BookChapter,
  BookProgress,
  BrowserCachePrefs,
  LocalBookCacheMeta,
  ReaderWebChapter,
} from '@/types'

const DB_NAME = 'legado-book-content-cache'
const DB_VERSION = 1
const CATALOG_STORE = 'catalogs'
const CHAPTER_STORE = 'chapters'
const META_STORE = 'bookMeta'

const PREFS_KEY = 'legado_browser_cache_prefs'
const PENDING_PROGRESS_KEY = 'legado_pending_progress_map'

export const DEFAULT_BROWSER_CACHE_PREFS: BrowserCachePrefs = {
  enabled: true,
  autoSyncCurrentBook: true,
}

interface CachedCatalogRecord {
  bookUrl: string
  bookName: string
  chapters: BookChapter[]
  totalChapters: number
  bytes: number
  updatedAt: number
}

interface CachedChapterRecord {
  key: string // `${bookUrl}#${index}`
  bookUrl: string
  index: number
  data: ReaderWebChapter
  bytes: number
  updatedAt: number
}

export interface LocalBookCacheStats {
  bookCount: number
  chapterCount: number
  totalBytes: number
}

let dbPromise: Promise<IDBDatabase | null> | null = null

function chapterKey(bookUrl: string, index: number): string {
  return `${bookUrl}#${index}`
}

function estimateJsonBytes(val: unknown): number {
  try {
    const str = JSON.stringify(val)
    // UTF-8 byte approximation for mixed CJK/ASCII JSON
    return new Blob([str]).size
  } catch {
    return 0
  }
}

export function loadBrowserCachePrefs(): BrowserCachePrefs {
  try {
    const raw = localStorage.getItem(PREFS_KEY)
    if (!raw) return { ...DEFAULT_BROWSER_CACHE_PREFS }
    const parsed = JSON.parse(raw) as Partial<BrowserCachePrefs>
    return {
      enabled: parsed.enabled ?? DEFAULT_BROWSER_CACHE_PREFS.enabled,
      autoSyncCurrentBook:
        parsed.autoSyncCurrentBook ?? DEFAULT_BROWSER_CACHE_PREFS.autoSyncCurrentBook,
    }
  } catch {
    return { ...DEFAULT_BROWSER_CACHE_PREFS }
  }
}

export function saveBrowserCachePrefs(prefs: BrowserCachePrefs): void {
  try {
    localStorage.setItem(PREFS_KEY, JSON.stringify(prefs))
  } catch {
    // ignore storage errors
  }
}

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
        if (!db.objectStoreNames.contains(CATALOG_STORE)) {
          db.createObjectStore(CATALOG_STORE, { keyPath: 'bookUrl' })
        }
        if (!db.objectStoreNames.contains(CHAPTER_STORE)) {
          const chStore = db.createObjectStore(CHAPTER_STORE, { keyPath: 'key' })
          chStore.createIndex('byBook', 'bookUrl', { unique: false })
        }
        if (!db.objectStoreNames.contains(META_STORE)) {
          db.createObjectStore(META_STORE, { keyPath: 'bookUrl' })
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

export async function getLocalCatalog(bookUrl: string): Promise<BookChapter[] | null> {
  if (!bookUrl) return null
  const db = await openDb()
  if (!db) return null
  return new Promise(resolve => {
    try {
      const tx = db.transaction(CATALOG_STORE, 'readonly')
      const req = tx.objectStore(CATALOG_STORE).get(bookUrl)
      req.onsuccess = () => {
        const rec = req.result as CachedCatalogRecord | undefined
        resolve(rec?.chapters?.length ? rec.chapters : null)
      }
      req.onerror = () => resolve(null)
    } catch {
      resolve(null)
    }
  })
}

export async function saveLocalCatalog(
  bookUrl: string,
  bookName: string,
  chapters: BookChapter[],
): Promise<void> {
  if (!bookUrl || !chapters.length) return
  const db = await openDb()
  if (!db) return
  const now = Date.now()
  const bytes = estimateJsonBytes(chapters)
  await new Promise<void>(resolve => {
    try {
      const tx = db.transaction([CATALOG_STORE, META_STORE], 'readwrite')
      const catStore = tx.objectStore(CATALOG_STORE)
      const metaStore = tx.objectStore(META_STORE)
      const rec: CachedCatalogRecord = {
        bookUrl,
        bookName,
        chapters,
        totalChapters: chapters.length,
        bytes,
        updatedAt: now,
      }
      catStore.put(rec)
      const metaReq = metaStore.get(bookUrl)
      metaReq.onsuccess = () => {
        const prev = metaReq.result as LocalBookCacheMeta | undefined
        if (prev) {
          metaStore.put({
            ...prev,
            bookName: bookName || prev.bookName,
            totalChapters: Math.max(prev.totalChapters, chapters.length),
            updatedAt: now,
          })
        }
      }
      tx.oncomplete = () => resolve()
      tx.onerror = () => resolve()
    } catch {
      resolve()
    }
  })
}

export async function getLocalChapter(
  bookUrl: string,
  index: number,
): Promise<ReaderWebChapter | null> {
  if (!bookUrl) return null
  const db = await openDb()
  if (!db) return null
  return new Promise(resolve => {
    try {
      const tx = db.transaction(CHAPTER_STORE, 'readonly')
      const req = tx.objectStore(CHAPTER_STORE).get(chapterKey(bookUrl, index))
      req.onsuccess = () => {
        const rec = req.result as CachedChapterRecord | undefined
        resolve(rec?.data || null)
      }
      req.onerror = () => resolve(null)
    } catch {
      resolve(null)
    }
  })
}

export async function getLocalCachedIndices(bookUrl: string): Promise<Set<number>> {
  const result = new Set<number>()
  if (!bookUrl) return result
  const db = await openDb()
  if (!db) return result
  return new Promise(resolve => {
    try {
      const tx = db.transaction(CHAPTER_STORE, 'readonly')
      const index = tx.objectStore(CHAPTER_STORE).index('byBook')
      const cursorReq = index.openKeyCursor(IDBKeyRange.only(bookUrl))
      cursorReq.onsuccess = () => {
        const cursor = cursorReq.result
        if (cursor) {
          const pk = String(cursor.primaryKey)
          const hashPos = pk.lastIndexOf('#')
          if (hashPos >= 0) {
            const idx = Number(pk.slice(hashPos + 1))
            if (!Number.isNaN(idx)) result.add(idx)
          }
          cursor.continue()
        } else {
          resolve(result)
        }
      }
      cursorReq.onerror = () => resolve(result)
    } catch {
      resolve(result)
    }
  })
}

async function recomputeBookMeta(
  db: IDBDatabase,
  bookUrl: string,
  bookName: string,
  totalChaptersHint: number,
): Promise<LocalBookCacheMeta | null> {
  return new Promise(resolve => {
    try {
      const tx = db.transaction([CHAPTER_STORE, CATALOG_STORE, META_STORE], 'readwrite')
      const chStore = tx.objectStore(CHAPTER_STORE)
      const catStore = tx.objectStore(CATALOG_STORE)
      const metaStore = tx.objectStore(META_STORE)

      let cachedCount = 0
      let totalBytes = 0
      let resolvedTotal = totalChaptersHint
      let resolvedName = bookName

      const catReq = catStore.get(bookUrl)
      catReq.onsuccess = () => {
        const cat = catReq.result as CachedCatalogRecord | undefined
        if (cat) {
          totalBytes += cat.bytes || 0
          resolvedTotal = Math.max(resolvedTotal, cat.totalChapters || 0)
          if (!resolvedName && cat.bookName) resolvedName = cat.bookName
        }
      }

      const byBook = chStore.index('byBook')
      const cursorReq = byBook.openCursor(IDBKeyRange.only(bookUrl))
      cursorReq.onsuccess = () => {
        const cursor = cursorReq.result
        if (cursor) {
          const rec = cursor.value as CachedChapterRecord
          cachedCount++
          totalBytes += rec.bytes || 0
          cursor.continue()
        } else {
          if (cachedCount === 0) {
            metaStore.delete(bookUrl)
            resolve(null)
            return
          }
          const meta: LocalBookCacheMeta = {
            bookUrl,
            bookName: resolvedName,
            cachedCount,
            totalChapters: Math.max(resolvedTotal, cachedCount),
            totalBytes,
            updatedAt: Date.now(),
          }
          metaStore.put(meta)
          resolve(meta)
        }
      }
      cursorReq.onerror = () => resolve(null)
    } catch {
      resolve(null)
    }
  })
}

export async function saveLocalChaptersBatch(
  bookUrl: string,
  bookName: string,
  items: { index: number; data: ReaderWebChapter }[],
  totalChaptersHint = 0,
): Promise<LocalBookCacheMeta | null> {
  if (!bookUrl || items.length === 0) return null
  const db = await openDb()
  if (!db) return null
  const now = Date.now()
  const records: CachedChapterRecord[] = items.map(item => ({
    key: chapterKey(bookUrl, item.index),
    bookUrl,
    index: item.index,
    data: item.data,
    bytes: estimateJsonBytes(item.data),
    updatedAt: now,
  }))

  await new Promise<void>(resolve => {
    try {
      const tx = db.transaction(CHAPTER_STORE, 'readwrite')
      const store = tx.objectStore(CHAPTER_STORE)
      for (const rec of records) {
        store.put(rec)
      }
      tx.oncomplete = () => resolve()
      tx.onerror = () => resolve()
    } catch {
      resolve()
    }
  })

  return recomputeBookMeta(db, bookUrl, bookName, totalChaptersHint)
}

export async function saveLocalChapter(
  bookUrl: string,
  bookName: string,
  index: number,
  data: ReaderWebChapter,
  totalChaptersHint = 0,
): Promise<LocalBookCacheMeta | null> {
  return saveLocalChaptersBatch(bookUrl, bookName, [{ index, data }], totalChaptersHint)
}

export async function getAllLocalBookMetas(): Promise<LocalBookCacheMeta[]> {
  const db = await openDb()
  if (!db) return []
  return new Promise(resolve => {
    try {
      const tx = db.transaction(META_STORE, 'readonly')
      const req = tx.objectStore(META_STORE).getAll()
      req.onsuccess = () => resolve((req.result as LocalBookCacheMeta[]) || [])
      req.onerror = () => resolve([])
    } catch {
      resolve([])
    }
  })
}

export async function getLocalBookCacheStats(): Promise<LocalBookCacheStats> {
  const metas = await getAllLocalBookMetas()
  let chapterCount = 0
  let totalBytes = 0
  for (const m of metas) {
    chapterCount += m.cachedCount || 0
    totalBytes += m.totalBytes || 0
  }
  return {
    bookCount: metas.length,
    chapterCount,
    totalBytes,
  }
}

export async function clearLocalBookCache(bookUrl: string): Promise<void> {
  if (!bookUrl) return
  const db = await openDb()
  if (!db) return
  await new Promise<void>(resolve => {
    try {
      const tx = db.transaction([CHAPTER_STORE, CATALOG_STORE, META_STORE], 'readwrite')
      const chStore = tx.objectStore(CHAPTER_STORE)
      const cursorReq = chStore.index('byBook').openKeyCursor(IDBKeyRange.only(bookUrl))
      cursorReq.onsuccess = () => {
        const cursor = cursorReq.result
        if (cursor) {
          chStore.delete(cursor.primaryKey)
          cursor.continue()
        }
      }
      tx.objectStore(CATALOG_STORE).delete(bookUrl)
      tx.objectStore(META_STORE).delete(bookUrl)
      tx.oncomplete = () => resolve()
      tx.onerror = () => resolve()
    } catch {
      resolve()
    }
  })
}

export async function clearAllLocalBookCaches(): Promise<void> {
  const db = await openDb()
  if (!db) return
  await new Promise<void>(resolve => {
    try {
      const tx = db.transaction([CHAPTER_STORE, CATALOG_STORE, META_STORE], 'readwrite')
      tx.objectStore(CHAPTER_STORE).clear()
      tx.objectStore(CATALOG_STORE).clear()
      tx.objectStore(META_STORE).clear()
      tx.oncomplete = () => resolve()
      tx.onerror = () => resolve()
    } catch {
      resolve()
    }
  })
}

// Offline reading progress queue (flushed automatically when connectivity returns)
export function queueOfflineProgress(progress: BookProgress): void {
  const key = progress.url || `${progress.name}|${progress.author}`
  try {
    const raw = localStorage.getItem(PENDING_PROGRESS_KEY)
    const map: Record<string, BookProgress> = raw ? JSON.parse(raw) : {}
    map[key] = progress
    localStorage.setItem(PENDING_PROGRESS_KEY, JSON.stringify(map))
  } catch {
    // ignore
  }
}

export function getOfflineProgressQueue(): Record<string, BookProgress> {
  try {
    const raw = localStorage.getItem(PENDING_PROGRESS_KEY)
    return raw ? (JSON.parse(raw) as Record<string, BookProgress>) : {}
  } catch {
    return {}
  }
}

export function clearOfflineProgressEntry(key: string): void {
  try {
    const map = getOfflineProgressQueue()
    if (key in map) {
      delete map[key]
      localStorage.setItem(PENDING_PROGRESS_KEY, JSON.stringify(map))
    }
  } catch {
    // ignore
  }
}
