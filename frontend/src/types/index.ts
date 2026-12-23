export interface ApiResponse<T> {
  isSuccess: boolean
  errorMsg: string
  data: T
}

export interface Book {
  bookUrl: string
  tocUrl?: string
  origin: string
  originName: string
  name: string
  author: string
  kind?: string
  coverUrl?: string
  customCoverUrl?: string
  intro?: string
  customIntro?: string
  listIntro?: string
  type: number
  group: number
  latestChapterTitle?: string
  latestChapterTime: number
  lastCheckTime: number
  totalChapterNum: number
  durChapterTitle?: string
  durChapterIndex: number
  durChapterPos: number
  durChapterTime: number
  wordCount?: string
  order: number
  syncTime?: number
}

export interface SearchBook {
  bookUrl: string
  origin: string
  originName: string
  type: number
  name: string
  author: string
  kind?: string
  coverUrl?: string
  intro?: string
  wordCount?: string
  latestChapterTitle?: string
  tocUrl?: string
}

export interface BookChapter {
  url: string
  title: string
  isVolume?: boolean
  tocLevel?: number
  baseUrl?: string
  bookUrl: string
  index: number
  isVip?: boolean
  isPay?: boolean
  tag?: string
}

export interface BookProgress {
  url?: string
  name: string
  author: string
  durChapterIndex: number
  durChapterPos: number
  durChapterTime: number
  durChapterTitle?: string
}

export interface ReaderWebParagraph {
  html: string
  start: number
  endExclusive: number
}

export interface ReaderWebChapter {
  title: string
  characterCount: number
  paragraphs: ReaderWebParagraph[]
}

export interface BookSource {
  bookSourceUrl: string
  bookSourceName: string
  bookSourceGroup?: string
  bookSourceType?: number
  bookUrlPattern?: string
  customOrder?: number
  enabled?: boolean
  enabledExplore?: boolean
  header?: string
  searchUrl?: string
  exploreUrl?: string
  bookSourceComment?: string
  ruleSearch?: Record<string, unknown>
  ruleExplore?: Record<string, unknown>
  ruleBookInfo?: Record<string, unknown>
  ruleToc?: Record<string, unknown>
  ruleContent?: Record<string, unknown>
  [key: string]: unknown
}

export interface RssSource {
  sourceUrl: string
  sourceName: string
  sourceGroup?: string
  sourceIcon?: string
  enabled?: boolean
  sourceComment?: string
  [key: string]: unknown
}

export interface ReplaceRule {
  id: number
  name: string
  group?: string
  pattern: string
  replacement: string
  scope?: string
  scopeTitle: boolean
  scopeContent: boolean
  excludeScope?: string
  isEnabled: boolean
  isRegex: boolean
  timeoutMillisecond: number
  order: number
}

export interface BookGroup {
  groupId: number
  groupName: string
  order: number
  show: boolean
}

export type ReaderThemeId = 'paper' | 'parchment' | 'celadon' | 'mist' | 'charcoal' | 'oled' | 'custom'
export type ReaderLayoutMode = 'scroll' | 'columns'

export interface WebReadConfig {
  themeId: ReaderThemeId
  customBg: string
  customPageBg: string
  customText: string
  paperTexture: boolean
  fontId: string // 'lxgw-wenkai' | 'sans' | 'serif' | 'fangsong' | 'custom:<name>'
  customFontName: string
  fontSize: number
  lineHeight: number
  paragraphSpacing: number
  letterSpacing: number
  readWidth: number
  indent: boolean
  justify: boolean
  layoutMode: ReaderLayoutMode
  infiniteLoading: boolean
  showHeaderFooter: boolean
  autoPage: boolean
  autoPageSpeed: number
}

export const DEFAULT_READ_CONFIG: WebReadConfig = {
  themeId: 'parchment',
  customBg: '#EFECE2',
  customPageBg: '#F6F3EA',
  customText: '#2C261E',
  paperTexture: true,
  fontId: 'lxgw-wenkai',
  customFontName: '',
  fontSize: 19,
  lineHeight: 1.85,
  paragraphSpacing: 0.85,
  letterSpacing: 0.02,
  readWidth: 820,
  indent: true,
  justify: true,
  layoutMode: 'scroll',
  infiniteLoading: true,
  showHeaderFooter: true,
  autoPage: false,
  autoPageSpeed: 12,
}

export interface FontInfo {
  name: string
  fileName: string
  url: string
  format: string
}

export interface BuiltInBackupFile {
  name: string
  relativePath: string
  size: number
  lastModified: number
}

export interface ExternalWebDavSettings {
  configured?: boolean
  url: string
  account: string
  password?: string
  hasPassword?: boolean
  dir: string
  syncBookProgress: boolean
  syncBookProgressPlus: boolean
  autoSyncBackup?: boolean
  autoSyncReadRecord?: boolean
  syncIntervalSeconds: number
  lastAutoBackupName?: string
  lastAutoBackupTime?: number
}

export interface SyncStatusResponse {
  webDavServerEnabled: boolean
  webDavAutoImportBackup: boolean
  webDavDefaultDir: string
  webDavUsername: string
  lastSyncTime: number
  lastSyncMessage: string
  builtInBackups: BuiltInBackupFile[]
  externalWebDav: ExternalWebDavSettings
}

export interface BackupImportSummary {
  booksImported: number
  booksUpdated: number
  bookSourcesImported: number
  rssSourcesImported: number
  replaceRulesImported: number
  bookGroupsImported: number
  txtTocRulesImported: number
  readRecordsImported?: number
}

export type HomeHeaderStyle = 'hidden' | 'diagonal' | 'dimensional'

export type HomeDashboardSectionId =
  | 'recentBook'
  | 'totalReadBooks'
  | 'totalReadTime'
  | 'recentBooks'
  | 'dailyGoal'
  | 'webDavBackup'

export interface HomeDashboardPrefs {
  headerStyle: HomeHeaderStyle
  visibleSections: HomeDashboardSectionId[]
}

export interface HomeRecentBook {
  bookUrl: string
  name: string
  author: string
  origin: string
  originName: string
  coverUrl?: string
  durChapterTitle?: string
  durChapterIndex: number
  durChapterPos: number
  totalChapterNum: number
  durChapterTime: number
  progress: number
}

export interface HomeLatestBackup {
  name: string
  source: 'builtin' | 'external'
  lastModify: number
}

export interface HomeDashboardResponse {
  totalBooks: number
  totalReadBooks: number
  totalReadTimeMillis: number
  todayReadTimeMillis: number
  dailyGoalMinutes: number
  recentBooks: HomeRecentBook[]
  bookSourceCount: number
  rssSourceCount: number
  replaceRuleCount: number
  enabledReplaceRuleCount: number
  latestBackup: HomeLatestBackup | null
  externalWebDavConfigured: boolean
  lastSyncTime: number
  lastSyncMessage: string
  prefs: HomeDashboardPrefs
}

export interface ExploreSourceItem {
  bookSourceUrl: string
  bookSourceName: string
  bookSourceGroup?: string
  bookSourceType: number
  customOrder: number
  hasLoginUrl: boolean
  hasSearchUrl: boolean
}

export interface ExploreGroupCount {
  name: string
  count: number
}

export interface ExploreSourcesResponse {
  sources: ExploreSourceItem[]
  groups: ExploreGroupCount[]
  total: number
}

export interface ExploreKindStyle {
  layout_flexGrow: number
  layout_flexShrink: number
  layout_alignSelf: string
  layout_flexBasisPercent: number
  layout_wrapBefore: boolean
}

export interface ExploreKindItem {
  title: string
  displayName: string
  url?: string | null
  type: 'url' | 'text' | 'button' | 'toggle' | 'select' | string
  action?: string | null
  chars?: string[] | null
  default?: string | null
  value?: string | null
  style: ExploreKindStyle
}

export type BookShelfState = 'IN_SHELF' | 'SAME_NAME_AUTHOR' | 'NOT_IN_SHELF'

export interface ExploreBookItem {
  bookUrl: string
  origin: string
  originName: string
  type: number
  name: string
  author: string
  kind?: string | null
  coverUrl?: string | null
  intro?: string | null
  wordCount?: string | null
  latestChapterTitle?: string | null
  tocUrl?: string | null
  variable?: string | null
  shelfState: BookShelfState
  shelfBookUrl?: string | null
}

export interface ExploreBooksResponse {
  books: ExploreBookItem[]
  page: number
  hasMore: boolean
}

export interface ExploreBookInfoResponse {
  book: Book
  shelfState: BookShelfState
  shelfBookUrl?: string | null
  infoError?: string | null
}

export interface BookCacheTask {
  bookUrl: string
  bookName: string
  status: 'idle' | 'queued' | 'running' | 'completed' | 'failed' | 'cancelled'
  cachedCount: number
  totalCount: number
  failedCount: number
  cacheBytes: number
  lastError?: string | null
  updatedAt: number
}

export interface BookCacheSummary {
  totalBooks: number
  activeCount: number
  totalCachedChapters: number
  totalChapters: number
  totalCacheBytes: number
}

export interface BookCacheStatusResponse {
  autoCacheOnAdd: boolean
  concurrency: number
  tasks: BookCacheTask[]
  summary: BookCacheSummary
}

export interface BookCacheBundleChapter {
  index: number
  data: ReaderWebChapter
}

export interface BookCacheBundleResponse {
  bookUrl: string
  bookName: string
  totalChapters: number
  serverCachedCount: number
  from: number
  nextFrom: number
  hasMore: boolean
  chapters: BookCacheBundleChapter[]
}

export interface LocalBookCacheMeta {
  bookUrl: string
  bookName: string
  cachedCount: number
  totalChapters: number
  totalBytes: number
  updatedAt: number
}

export interface BrowserCachePrefs {
  enabled: boolean
  autoSyncCurrentBook: boolean
}
