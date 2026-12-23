import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '@/api/client'
import type {
  Book,
  BookCacheTask,
  BookChapter,
  BrowserCachePrefs,
  LocalBookCacheMeta,
  ReaderWebChapter,
} from '@/types'
import { buildMissingChunkPlan } from '@/utils/bookCachePlan'
import {
  clearAllLocalBookCaches,
  clearLocalBookCache,
  clearOfflineProgressEntry,
  getAllLocalBookMetas,
  getLocalCachedIndices,
  getOfflineProgressQueue,
  loadBrowserCachePrefs,
  saveBrowserCachePrefs,
  saveLocalCatalog,
  saveLocalChapter,
  saveLocalChaptersBatch,
} from '@/utils/bookContentCache'

export interface BrowserBookSyncProgress {
  bookUrl: string
  bookName: string
  synced: number
  total: number
  serverCached: number
}

export interface BrowserBookSyncResult {
  addedCount: number
  cachedCount: number
  totalCount: number
  serverCachedCount: number
  cancelled: boolean
}

const DEFAULT_CHUNK_SIZE = 60

export const useLocalCacheStore = defineStore('localCache', () => {
  const prefs = ref<BrowserCachePrefs>(loadBrowserCachePrefs())
  const bookMetas = ref<Record<string, LocalBookCacheMeta>>({})
  const activeSyncs = ref<Record<string, BrowserBookSyncProgress>>({})
  const initialized = ref(false)

  const controllers = new Map<string, AbortController>()
  const runningPromises = new Map<string, Promise<BrowserBookSyncResult>>()

  const totalBookCount = computed(() => Object.keys(bookMetas.value).length)
  const totalChapterCount = computed(() =>
    Object.values(bookMetas.value).reduce((sum, m) => sum + (m.cachedCount || 0), 0),
  )
  const totalBytes = computed(() =>
    Object.values(bookMetas.value).reduce((sum, m) => sum + (m.totalBytes || 0), 0),
  )
  const activeSyncCount = computed(() => Object.keys(activeSyncs.value).length)

  async function refreshMetas() {
    const metas = await getAllLocalBookMetas()
    const next: Record<string, LocalBookCacheMeta> = {}
    for (const m of metas) {
      next[m.bookUrl] = m
    }
    bookMetas.value = next
  }

  async function init() {
    if (initialized.value) {
      await refreshMetas()
      return
    }
    initialized.value = true
    await refreshMetas()

    // Request persistent storage quota so mobile browsers retain offline chapters
    if (typeof navigator !== 'undefined' && navigator.storage?.persist) {
      navigator.storage.persist().catch(() => {})
    }
    if (typeof window !== 'undefined') {
      window.addEventListener('online', () => {
        void flushPendingProgress()
      })
    }
    void flushPendingProgress()
  }

  function updatePrefs(patch: Partial<BrowserCachePrefs>) {
    prefs.value = { ...prefs.value, ...patch }
    saveBrowserCachePrefs(prefs.value)
  }

  function getBookMeta(bookUrl: string): LocalBookCacheMeta | null {
    return bookMetas.value[bookUrl] || null
  }

  function isSyncing(bookUrl: string): boolean {
    return Boolean(activeSyncs.value[bookUrl])
  }

  async function recordCatalog(bookUrl: string, bookName: string, chapters: BookChapter[]) {
    if (!prefs.value.enabled) return
    await saveLocalCatalog(bookUrl, bookName, chapters)
  }

  async function recordChapter(
    bookUrl: string,
    bookName: string,
    index: number,
    data: ReaderWebChapter,
    totalChaptersHint = 0,
  ) {
    if (!prefs.value.enabled) return
    const meta = await saveLocalChapter(bookUrl, bookName, index, data, totalChaptersHint)
    if (meta) {
      bookMetas.value = { ...bookMetas.value, [bookUrl]: meta }
    }
  }

  function cancelSync(bookUrl: string) {
    const ctrl = controllers.get(bookUrl)
    if (ctrl) {
      ctrl.abort()
      controllers.delete(bookUrl)
    }
    if (activeSyncs.value[bookUrl]) {
      const next = { ...activeSyncs.value }
      delete next[bookUrl]
      activeSyncs.value = next
    }
  }

  function cancelAllSyncs() {
    for (const url of Array.from(controllers.keys())) {
      cancelSync(url)
    }
  }

  async function syncBookToBrowser(
    book: Pick<Book, 'bookUrl' | 'name'> & {
      durChapterIndex?: number
      totalChapterNum?: number
    },
    opts?: { catalog?: BookChapter[]; chunkSize?: number },
  ): Promise<BrowserBookSyncResult> {
    const existing = runningPromises.get(book.bookUrl)
    if (existing) return existing

    const ctrl = new AbortController()
    controllers.set(book.bookUrl, ctrl)

    const job = (async (): Promise<BrowserBookSyncResult> => {
      let addedCount = 0
      let totalCount = book.totalChapterNum || opts?.catalog?.length || 0
      let serverCachedCount = 0
      let cachedCount = bookMetas.value[book.bookUrl]?.cachedCount || 0

      try {
        activeSyncs.value = {
          ...activeSyncs.value,
          [book.bookUrl]: {
            bookUrl: book.bookUrl,
            bookName: book.name,
            synced: cachedCount,
            total: totalCount,
            serverCached: 0,
          },
        }

        // 1. Ensure catalog is saved locally too
        let catalog = opts?.catalog
        if (!catalog || catalog.length === 0) {
          const catRes = await api.getChapterList(book.bookUrl)
          if (catRes.isSuccess && Array.isArray(catRes.data) && catRes.data.length > 0) {
            catalog = catRes.data
          }
        }
        if (catalog && catalog.length > 0) {
          totalCount = catalog.length
          await saveLocalCatalog(book.bookUrl, book.name, catalog)
        }

        if (ctrl.signal.aborted) {
          return { addedCount, cachedCount, totalCount, serverCachedCount, cancelled: true }
        }

        // 2. Determine which chapter indices are missing in browser IndexedDB
        const cachedIndices = await getLocalCachedIndices(book.bookUrl)
        cachedCount = cachedIndices.size

        // If totalCount still unknown, probe first chunk
        const chunkSize = opts?.chunkSize || DEFAULT_CHUNK_SIZE
        if (totalCount === 0) {
          const probe = await api.getBookCacheBundle(book.bookUrl, 0, chunkSize, ctrl.signal)
          if (probe.isSuccess && probe.data) {
            totalCount = probe.data.totalChapters
            serverCachedCount = probe.data.serverCachedCount
            if (probe.data.chapters.length > 0) {
              const meta = await saveLocalChaptersBatch(
                book.bookUrl,
                book.name,
                probe.data.chapters,
                totalCount,
              )
              for (const ch of probe.data.chapters) cachedIndices.add(ch.index)
              addedCount += probe.data.chapters.length
              if (meta) {
                bookMetas.value = { ...bookMetas.value, [book.bookUrl]: meta }
                cachedCount = meta.cachedCount
              }
            }
          }
        }

        const plan = buildMissingChunkPlan(
          totalCount,
          book.durChapterIndex || 0,
          cachedIndices,
          chunkSize,
        )

        for (const step of plan) {
          if (ctrl.signal.aborted) {
            return { addedCount, cachedCount, totalCount, serverCachedCount, cancelled: true }
          }
          const res = await api.getBookCacheBundle(book.bookUrl, step.from, step.limit, ctrl.signal)
          if (!res.isSuccess || !res.data) break

          totalCount = Math.max(totalCount, res.data.totalChapters)
          serverCachedCount = res.data.serverCachedCount

          const freshItems = res.data.chapters.filter(c => !cachedIndices.has(c.index))
          if (freshItems.length > 0) {
            const meta = await saveLocalChaptersBatch(
              book.bookUrl,
              book.name,
              freshItems,
              totalCount,
            )
            for (const c of freshItems) cachedIndices.add(c.index)
            addedCount += freshItems.length
            if (meta) {
              bookMetas.value = { ...bookMetas.value, [book.bookUrl]: meta }
              cachedCount = meta.cachedCount
            }
          }

          activeSyncs.value = {
            ...activeSyncs.value,
            [book.bookUrl]: {
              bookUrl: book.bookUrl,
              bookName: book.name,
              synced: cachedCount,
              total: serverCachedCount > 0 ? Math.min(totalCount, serverCachedCount) : totalCount,
              serverCached: serverCachedCount,
            },
          }

          // Stop early if we already pulled every chapter currently cached on the server
          if (serverCachedCount > 0 && cachedCount >= serverCachedCount) {
            break
          }
        }

        return {
          addedCount,
          cachedCount,
          totalCount,
          serverCachedCount,
          cancelled: ctrl.signal.aborted,
        }
      } catch (e: any) {
        if (e?.name === 'CanceledError' || e?.name === 'AbortError' || ctrl.signal.aborted) {
          return { addedCount, cachedCount, totalCount, serverCachedCount, cancelled: true }
        }
        throw e
      } finally {
        controllers.delete(book.bookUrl)
        runningPromises.delete(book.bookUrl)
        if (activeSyncs.value[book.bookUrl]) {
          const next = { ...activeSyncs.value }
          delete next[book.bookUrl]
          activeSyncs.value = next
        }
      }
    })()

    runningPromises.set(book.bookUrl, job)
    return job
  }

  async function syncAllServerCachedBooks(
    books: Book[],
    serverTasks: Record<string, BookCacheTask>,
  ): Promise<{ booksSynced: number; chaptersAdded: number }> {
    let booksSynced = 0
    let chaptersAdded = 0
    for (const b of books) {
      const isLocal =
        b.origin === 'loc_book' ||
        Boolean(b.origin?.startsWith('webDav::')) ||
        ((b.type || 0) & 256) !== 0
      const srv = serverTasks[b.bookUrl]
      const available = isLocal ? b.totalChapterNum || 1 : srv?.cachedCount || 0
      if (available <= 0) continue

      const localCount = bookMetas.value[b.bookUrl]?.cachedCount || 0
      if (!isLocal && srv && localCount >= srv.cachedCount) continue
      if (isLocal && b.totalChapterNum > 0 && localCount >= b.totalChapterNum) continue

      try {
        const res = await syncBookToBrowser(b)
        if (!res.cancelled && res.cachedCount > 0) {
          booksSynced++
          chaptersAdded += res.addedCount
        }
      } catch {
        // continue with next book
      }
    }
    return { booksSynced, chaptersAdded }
  }

  async function clearBook(bookUrl: string) {
    cancelSync(bookUrl)
    await clearLocalBookCache(bookUrl)
    if (bookMetas.value[bookUrl]) {
      const next = { ...bookMetas.value }
      delete next[bookUrl]
      bookMetas.value = next
    }
  }

  async function clearAllBooks() {
    cancelAllSyncs()
    await clearAllLocalBookCaches()
    bookMetas.value = {}
  }

  async function flushPendingProgress(): Promise<number> {
    const pending = getOfflineProgressQueue()
    const entries = Object.entries(pending)
    if (entries.length === 0) return 0
    let flushed = 0
    for (const [key, prog] of entries) {
      try {
        const res = await api.saveBookProgress(prog)
        if (res.isSuccess) {
          clearOfflineProgressEntry(key)
          flushed++
        }
      } catch {
        // still offline; retry later
        break
      }
    }
    return flushed
  }

  return {
    prefs,
    bookMetas,
    activeSyncs,
    totalBookCount,
    totalChapterCount,
    totalBytes,
    activeSyncCount,
    init,
    refreshMetas,
    updatePrefs,
    getBookMeta,
    isSyncing,
    recordCatalog,
    recordChapter,
    syncBookToBrowser,
    syncAllServerCachedBooks,
    cancelSync,
    cancelAllSyncs,
    clearBook,
    clearAllBooks,
    flushPendingProgress,
  }
})
