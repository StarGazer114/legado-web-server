import axios from 'axios'
import type {
  ApiResponse,
  BackupImportSummary,
  Book,
  BookCacheBundleResponse,
  BookCacheStatusResponse,
  BookChapter,
  BookGroup,
  BookProgress,
  BookSource,
  ExploreBookInfoResponse,
  ExploreBookItem,
  ExploreBooksResponse,
  ExploreKindItem,
  ExploreSourcesResponse,
  ExternalWebDavSettings,
  FontInfo,
  HomeDashboardPrefs,
  HomeDashboardResponse,
  ReaderWebChapter,
  ReplaceRule,
  RssSource,
  SearchBook,
  SyncStatusResponse,
  WebReadConfig,
} from '@/types'

const http = axios.create({
  baseURL: '/',
  withCredentials: true,
  timeout: 30000,
})

let unauthorizedHandler: (() => void) | null = null

export function setUnauthorizedHandler(fn: () => void) {
  unauthorizedHandler = fn
}

http.interceptors.response.use(
  res => res,
  err => {
    if (err?.response?.status === 401) {
      unauthorizedHandler?.()
    }
    return Promise.reject(err)
  },
)

/**
 * Resolves same-origin, same-port WebSocket URL (reverse-proxy & HTTPS 443 safe).
 */
export function resolveWsUrl(path: string): string {
  const proto = location.protocol === 'https:' ? 'wss:' : 'ws:'
  const clean = path.startsWith('/') ? path : `/${path}`
  return `${proto}//${location.host}${clean}`
}

export const api = {
  // Auth
  async getAuthStatus() {
    const { data } = await http.get<
      ApiResponse<{
        authEnabled: boolean
        authenticated: boolean
        username: string
        hasCustomPassword?: boolean
      }>
    >('/api/server/auth/status')
    return data
  },
  async login(username: string, password: string) {
    const { data } = await http.post<ApiResponse<{ token: string; username: string }>>(
      '/api/server/auth/login',
      { username, password },
    )
    return data
  },
  async logout() {
    const { data } = await http.post<ApiResponse<boolean>>('/api/server/auth/logout')
    return data
  },
  async changePassword(currentPassword: string, newPassword: string, newUsername?: string) {
    const { data } = await http.post<ApiResponse<{ username: string; token: string }>>(
      '/api/server/auth/changePassword',
      {
        currentPassword,
        newPassword,
        newUsername: newUsername?.trim() || undefined,
      },
    )
    return data
  },

  // Home dashboard & reading stats
  async getHomeDashboard() {
    const { data } = await http.get<ApiResponse<HomeDashboardResponse>>('/api/server/home/dashboard')
    return data
  },
  async sendReadingHeartbeat(durationMs: number, bookUrl?: string) {
    const { data } = await http.post<
      ApiResponse<{ todayReadTimeMillis: number; totalReadTimeMillis: number }>
    >('/api/server/home/heartbeat', { bookUrl, durationMs })
    return data
  },
  sendReadingHeartbeatBeacon(durationMs: number, bookUrl?: string) {
    if (durationMs <= 0) return
    try {
      const blob = new Blob([JSON.stringify({ bookUrl, durationMs })], {
        type: 'application/json',
      })
      navigator.sendBeacon('/api/server/home/heartbeat', blob)
    } catch {
      // ignore
    }
  },
  async updateReadingGoal(minutes: number) {
    const { data } = await http.post<ApiResponse<{ dailyGoalMinutes: number }>>(
      '/api/server/home/goal',
      { minutes },
    )
    return data
  },
  async getHomePrefs() {
    const { data } = await http.get<ApiResponse<HomeDashboardPrefs>>('/api/server/home/prefs')
    return data
  },
  async saveHomePrefs(prefs: HomeDashboardPrefs) {
    const { data } = await http.post<ApiResponse<HomeDashboardPrefs>>('/api/server/home/prefs', prefs)
    return data
  },

  // Bookshelf & Reading
  async getBookshelf(sort = 0) {
    const { data } = await http.get<ApiResponse<Book[]>>('/getBookshelf', { params: { sort } })
    return data
  },
  async getBookGroups() {
    const { data } = await http.get<ApiResponse<BookGroup[]>>('/api/server/bookGroups')
    return data
  },
  async getChapterList(bookUrl: string) {
    const { data } = await http.get<ApiResponse<BookChapter[]>>('/getChapterList', {
      params: { url: bookUrl },
      timeout: 120000,
    })
    return data
  },
  async refreshToc(bookUrl: string) {
    const { data } = await http.get<ApiResponse<BookChapter[]>>('/refreshToc', {
      params: { url: bookUrl },
      timeout: 120000,
    })
    return data
  },
  async getBookContent(bookUrl: string, index: number, signal?: AbortSignal) {
    const { data } = await http.get<ApiResponse<ReaderWebChapter>>('/getBookContent', {
      params: { format: 'semantic', url: bookUrl, index },
      signal,
    })
    return data
  },
  async saveBook(book: Partial<Book> | SearchBook) {
    const { data } = await http.post<ApiResponse<string>>('/saveBook', book)
    return data
  },
  async deleteBook(book: Book) {
    const { data } = await http.post<ApiResponse<string>>('/deleteBook', book)
    return data
  },
  async saveBookProgress(progress: BookProgress) {
    const { data } = await http.post<ApiResponse<string>>('/saveBookProgress', progress)
    return data
  },
  saveBookProgressWithBeacon(progress: BookProgress) {
    if (!progress) return
    try {
      const blob = new Blob([JSON.stringify(progress)], { type: 'application/json' })
      navigator.sendBeacon('/saveBookProgress', blob)
    } catch {
      fetch('/saveBookProgress', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(progress),
        credentials: 'include',
        keepalive: true,
      }).catch(() => {})
    }
  },
  async addLocalBook(file: File) {
    const form = new FormData()
    form.append('fileName', file.name)
    form.append('fileData', file)
    const { data } = await http.post<ApiResponse<Book>>('/addLocalBook', form, {
      timeout: 120000,
    })
    return data
  },
  async getReadConfig(): Promise<Partial<WebReadConfig> | null> {
    const { data } = await http.get<ApiResponse<string>>('/getReadConfig')
    if (data.isSuccess && data.data) {
      try {
        return JSON.parse(data.data)
      } catch {
        return null
      }
    }
    return null
  },
  async saveReadConfig(config: WebReadConfig) {
    const { data } = await http.post<ApiResponse<string>>('/saveReadConfig', config)
    return data
  },

  // Media proxies
  getProxyCoverUrl(coverUrl?: string, sourceOrigin?: string): string {
    if (!coverUrl) return ''
    if (coverUrl.startsWith('/cover?')) return coverUrl
    const base = `/cover?path=${encodeURIComponent(coverUrl)}`
    if (sourceOrigin && !sourceOrigin.startsWith('loc_book') && !sourceOrigin.startsWith('webDav::')) {
      return `${base}&source=${encodeURIComponent(sourceOrigin)}`
    }
    return base
  },
  getProxyImageUrl(bookUrl: string, src: string, width = 800): string {
    if (src.startsWith('/image?')) return src
    return `/image?url=${encodeURIComponent(bookUrl)}&path=${encodeURIComponent(src)}&width=${width}`
  },

  // Sources
  async getBookSources() {
    const { data } = await http.get<ApiResponse<BookSource[]>>('/getBookSources')
    return data
  },
  async saveBookSource(src: BookSource) {
    const { data } = await http.post<ApiResponse<string>>('/saveBookSource', src)
    return data
  },
  async saveBookSources(list: BookSource[]) {
    const { data } = await http.post<ApiResponse<BookSource[]>>('/saveBookSources', list)
    return data
  },
  async deleteBookSources(list: BookSource[]) {
    const { data } = await http.post<ApiResponse<string>>('/deleteBookSources', list)
    return data
  },
  async getRssSources() {
    const { data } = await http.get<ApiResponse<RssSource[]>>('/getRssSources')
    return data
  },
  async saveRssSource(src: RssSource) {
    const { data } = await http.post<ApiResponse<string>>('/saveRssSource', src)
    return data
  },
  async saveRssSources(list: RssSource[]) {
    const { data } = await http.post<ApiResponse<RssSource[]>>('/saveRssSources', list)
    return data
  },
  async deleteRssSources(list: RssSource[]) {
    const { data } = await http.post<ApiResponse<string>>('/deleteRssSources', list)
    return data
  },

  // Replace rules
  async getReplaceRules() {
    const { data } = await http.get<ApiResponse<ReplaceRule[]>>('/api/server/replaceRules')
    return data
  },
  async saveReplaceRule(rule: ReplaceRule) {
    const { data } = await http.post<ApiResponse<ReplaceRule>>('/saveReplaceRule', rule)
    return data
  },
  async deleteReplaceRule(rule: ReplaceRule) {
    const { data } = await http.post<ApiResponse<ReplaceRule>>('/deleteReplaceRule', rule)
    return data
  },
  async testReplaceRule(rule: ReplaceRule, text: string) {
    const { data } = await http.post<ApiResponse<string>>('/testReplaceRule', { rule, text })
    return data
  },

  // Sync & Backup & Fonts
  async getSyncStatus() {
    const { data } = await http.get<ApiResponse<SyncStatusResponse>>('/api/server/sync/status')
    return data
  },
  async saveExternalWebDav(cfg: Partial<ExternalWebDavSettings>) {
    const { data } = await http.post<ApiResponse<boolean>>('/api/server/sync/config', cfg)
    return data
  },
  async testExternalWebDav(cfg: ExternalWebDavSettings) {
    const { data } = await http.post<ApiResponse<string>>('/api/server/sync/testExternal', cfg)
    return data
  },
  async pullProgress(force = false) {
    const { data } = await http.post<
      ApiResponse<{
        syncedBooks: number
        booksImported?: number
        readRecordsImported?: number
        importedBackupName?: string | null
        message: string
      }>
    >(
      '/api/server/sync/pullProgress',
      null,
      { params: { force }, timeout: 90000 },
    )
    return data
  },
  async pushProgress() {
    const { data } = await http.post<ApiResponse<{ pushedBooks: number; message: string }>>(
      '/api/server/sync/pushProgress',
    )
    return data
  },
  async listExternalBackups() {
    const { data } = await http.get<ApiResponse<string[]>>('/api/server/sync/backups')
    return data
  },
  async importBackup(source: 'builtin' | 'external', name: string) {
    const { data } = await http.post<ApiResponse<BackupImportSummary>>(
      '/api/server/sync/importBackup',
      { source, name },
      { timeout: 120000 },
    )
    return data
  },
  async exportBackup(target: 'builtin' | 'external') {
    const { data } = await http.post<ApiResponse<{ fileName: string }>>(
      '/api/server/sync/exportBackup',
      { target },
    )
    return data
  },
  async importZip(file: File) {
    const form = new FormData()
    form.append('file', file)
    const { data } = await http.post<ApiResponse<BackupImportSummary>>('/api/server/importZip', form, {
      timeout: 120000,
    })
    return data
  },
  async getCustomFonts() {
    const { data } = await http.get<ApiResponse<FontInfo[]>>('/api/server/fonts')
    return data
  },

  // Server-side online book chapter cache
  async getBookCacheStatus() {
    const { data } = await http.get<ApiResponse<BookCacheStatusResponse>>('/api/server/cache/status')
    return data
  },
  async getBookCacheBundle(bookUrl: string, from = 0, limit = 60, signal?: AbortSignal) {
    const { data } = await http.get<ApiResponse<BookCacheBundleResponse>>('/api/server/cache/bundle', {
      params: { url: bookUrl, from, limit },
      timeout: 90000,
      signal,
    })
    return data
  },
  async startBookCache(bookUrl?: string) {
    const { data } = await http.post<ApiResponse<{ started: number; bookUrl?: string }>>(
      '/api/server/cache/start',
      { bookUrl: bookUrl || '*' },
    )
    return data
  },
  async cancelBookCache(bookUrl?: string) {
    const { data } = await http.post<ApiResponse<{ cancelled: number }>>(
      '/api/server/cache/cancel',
      { bookUrl: bookUrl || '*' },
    )
    return data
  },
  async clearBookCache(bookUrl: string) {
    const { data } = await http.post<ApiResponse<boolean>>('/api/server/cache/clear', { bookUrl })
    return data
  },
  async saveBookCacheConfig(cfg: { autoCacheOnAdd?: boolean; concurrency?: number }) {
    const { data } = await http.post<ApiResponse<{ autoCacheOnAdd: boolean; concurrency: number }>>(
      '/api/server/cache/config',
      cfg,
    )
    return data
  },

  // Discovery / Explore
  async getExploreSources(group = '', q = '') {
    const { data } = await http.get<ApiResponse<ExploreSourcesResponse>>('/api/server/explore/sources', {
      params: {
        group: group || undefined,
        q: q || undefined,
      },
    })
    return data
  },
  async getExploreKinds(sourceUrl: string, refresh = false) {
    const { data } = await http.get<ApiResponse<ExploreKindItem[]>>('/api/server/explore/kinds', {
      params: { sourceUrl, refresh: refresh ? 'true' : undefined },
      timeout: 45000,
    })
    return data
  },
  async getExploreBooks(sourceUrl: string, exploreUrl: string, page = 1) {
    const { data } = await http.post<ApiResponse<ExploreBooksResponse>>(
      '/api/server/explore/books',
      { sourceUrl, exploreUrl, page },
      { timeout: 45000 },
    )
    return data
  },
  async getExploreBookInfo(item: Partial<ExploreBookItem> & { bookUrl: string; sourceUrl: string }) {
    const { data } = await http.post<ApiResponse<ExploreBookInfoResponse>>(
      '/api/server/explore/bookInfo',
      item,
      { timeout: 30000 },
    )
    return data
  },
  async searchInExploreSource(sourceUrl: string, keyword: string, page = 1) {
    const { data } = await http.post<ApiResponse<ExploreBooksResponse>>(
      '/api/server/explore/searchSource',
      { sourceUrl, keyword, page },
      { timeout: 45000 },
    )
    return data
  },
  async runExploreKindAction(
    sourceUrl: string,
    title: string,
    action?: string | null,
    values?: Record<string, string>,
  ) {
    const { data } = await http.post<ApiResponse<ExploreKindItem[]>>(
      '/api/server/explore/action',
      { sourceUrl, title, action, values: values || {} },
      { timeout: 30000 },
    )
    return data
  },
  async topExploreSource(sourceUrl: string) {
    const { data } = await http.post<ApiResponse<boolean>>('/api/server/explore/topSource', { sourceUrl })
    return data
  },
  async disableExploreSource(sourceUrl: string) {
    const { data } = await http.post<ApiResponse<boolean>>('/api/server/explore/disableSource', { sourceUrl })
    return data
  },

  // WebSockets
  searchBooksWs(
    keyword: string,
    onBatch: (books: SearchBook[]) => void,
    onDone: () => void,
    onError?: () => void,
  ): WebSocket {
    const ws = new WebSocket(resolveWsUrl('/searchBook'))
    ws.onopen = () => ws.send(JSON.stringify({ key: keyword }))
    ws.onmessage = ev => {
      try {
        const parsed = JSON.parse(ev.data)
        if (Array.isArray(parsed)) onBatch(parsed)
      } catch {
        // ignore text notices
      }
    }
    ws.onerror = () => onError?.()
    ws.onclose = () => onDone()
    return ws
  },

  debugSourceWs(
    type: 'book' | 'rss',
    tag: string,
    key: string,
    onLog: (line: string) => void,
    onDone: () => void,
  ): WebSocket {
    const ws = new WebSocket(resolveWsUrl(type === 'book' ? '/bookSourceDebug' : '/rssSourceDebug'))
    ws.onopen = () => ws.send(JSON.stringify({ tag, key }))
    ws.onmessage = ev => onLog(String(ev.data))
    ws.onerror = () => onLog('[WebSocket 连接出错]')
    ws.onclose = () => onDone()
    return ws
  },
}
