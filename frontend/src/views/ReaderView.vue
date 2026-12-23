<template>
  <div
    ref="rootRef"
    class="reader-root"
    :class="[
      config.themeId !== 'custom' ? `reader-theme-${config.themeId}` : '',
      { 'paper-grain': config.paperTexture, 'is-columns': isColumnsActive },
    ]"
    :style="customThemeVars"
    @mousemove="wakeDock"
  >
    <!-- 2px top reading progress hairline -->
    <div class="progress-hairline">
      <div class="progress-hairline-fill" :style="{ width: `${overallPercent}%` }" />
    </div>

    <!-- Whisper-quiet fixed header -->
    <header v-if="config.showHeaderFooter" class="reader-top-whisper">
      <span class="whisper-book">{{ book?.name || '正在阅读' }}</span>
      <span class="whisper-chapter">{{ activeChapterTitle }}</span>
    </header>

    <!-- Main canvas: Mode A — Single-Column Scroll (with infinite continuation) -->
    <main
      v-if="!isColumnsActive"
      ref="scrollViewportRef"
      class="scroll-canvas"
      @click="onCanvasClick"
    >
      <div
        class="reading-sheet"
        :style="{
          maxWidth: `${config.readWidth}px`,
          fontFamily: reader.activeFontFamily,
          fontSize: `${config.fontSize}px`,
          lineHeight: String(config.lineHeight),
          letterSpacing: `${config.letterSpacing}em`,
        }"
      >
        <div v-if="loadingInitial" class="state-box">
          <div class="loader-ring" />
          <span>正在加载章节正文…</span>
        </div>

        <div v-else-if="loadError" class="state-box">
          <p class="err-text">{{ loadError }}</p>
          <button class="btn btn-primary" @click.stop="jumpToChapter(currentIndex, currentPos)">
            重新加载
          </button>
        </div>

        <template v-else>
          <article
            v-for="block in loadedChapters"
            :key="block.index"
            :data-chapter-block="block.index"
            class="chapter-article"
          >
            <h1 class="chapter-heading">{{ block.data.title }}</h1>
            <div
              class="chapter-paragraphs"
              :class="{ 'is-indent': config.indent, 'is-justify': config.justify }"
              :style="{ '--para-gap': `${config.paragraphSpacing}em` }"
            >
              <p
                v-for="(p, pIdx) in block.data.paragraphs"
                :key="`${block.index}-${pIdx}`"
                class="reader-para"
                :data-ch-idx="block.index"
                :data-p-idx="pIdx"
                :data-start="p.start"
                v-html="rewriteParagraphHtml(p.html)"
              />
            </div>

            <div class="chapter-divider" aria-hidden="true">
              <span />
              <small>{{ block.index + 1 }} / {{ Math.max(1, catalog.length) }}</small>
              <span />
            </div>
          </article>

          <!-- Infinite load sentinel or explicit Prev/Next chapter navigation -->
          <div ref="bottomSentinelRef" class="chapter-footer-nav" @click.stop>
            <div v-if="loadingMore" class="loading-more">正在续载下一章…</div>
            <div class="chapter-nav-btns">
              <button
                class="nav-pill"
                :disabled="firstLoadedIndex <= 0"
                @click="jumpToChapter(firstLoadedIndex - 1, 0)"
              >
                <ChevronLeft :size="17" />
                <span>上一章</span>
              </button>
              <button class="nav-pill" @click="showCatalog = true">
                <List :size="16" />
                <span>目录</span>
              </button>
              <button
                class="nav-pill primary"
                :disabled="lastLoadedIndex >= catalog.length - 1"
                @click="jumpToChapter(lastLoadedIndex + 1, 0)"
              >
                <span>下一章</span>
                <ChevronRight :size="17" />
              </button>
            </div>
          </div>
        </template>
      </div>
    </main>

    <!-- Main canvas: Mode B — Dual-Column Paginated Spread (Readest / WeRead wide book feel) -->
    <main v-else class="columns-canvas" @click="onColumnsClick">
      <div class="spread-frame">
        <div v-if="loadingInitial" class="state-box">
          <div class="loader-ring" />
          <span>正在排版双栏书页…</span>
        </div>

        <div v-else-if="loadError" class="state-box">
          <p class="err-text">{{ loadError }}</p>
          <button class="btn btn-primary" @click.stop="jumpToChapter(currentIndex, currentPos)">
            重新加载
          </button>
        </div>

        <div v-else-if="activeChapterData" ref="spreadViewportRef" class="spread-viewport">
          <!-- Center spine shadow crease in 2-column mode -->
          <div v-if="isWideScreen" class="book-fold-crease" aria-hidden="true" />
          <div
            ref="spreadFlowRef"
            class="spread-flow"
            :class="{ 'is-indent': config.indent, 'is-justify': config.justify }"
            :style="{
              transform: `translateX(-${spreadPage * spreadStride}px)`,
              fontFamily: reader.activeFontFamily,
              fontSize: `${config.fontSize}px`,
              lineHeight: String(config.lineHeight),
              letterSpacing: `${config.letterSpacing}em`,
              '--para-gap': `${config.paragraphSpacing}em`,
              '--col-count': isWideScreen ? 2 : 1,
              '--col-gap': isWideScreen ? '68px' : '32px',
            }"
          >
            <h1 class="chapter-heading spread-heading">{{ activeChapterData.title }}</h1>
            <p
              v-for="(p, pIdx) in activeChapterData.paragraphs"
              :key="`col-${currentIndex}-${pIdx}`"
              class="reader-para"
              :data-ch-idx="currentIndex"
              :data-p-idx="pIdx"
              :data-start="p.start"
              v-html="rewriteParagraphHtml(p.html)"
            />
          </div>
        </div>
      </div>

      <!-- Subtle side page-turn buttons on desktop -->
      <button
        class="spread-arrow left"
        title="上一页 (←)"
        aria-label="上一页"
        @click.stop="prevSpreadPage"
      >
        <ChevronLeft :size="22" />
      </button>
      <button
        class="spread-arrow right"
        title="下一页 (→)"
        aria-label="下一页"
        @click.stop="nextSpreadPage"
      >
        <ChevronRight :size="22" />
      </button>
    </main>

    <!-- Whisper-quiet fixed footer -->
    <footer v-if="config.showHeaderFooter" class="reader-bottom-whisper">
      <span>
        {{ currentIndex + 1 }} / {{ Math.max(1, catalog.length) }} 章
        <template v-if="isColumnsActive"> · 第 {{ spreadPage + 1 }} / {{ spreadTotalPages }} 页</template>
      </span>
      <span class="whisper-right">
        <span v-if="syncBadgeText" class="sync-dot">{{ syncBadgeText }}</span>
        <span v-else-if="activeChapterLocalCached" class="sync-dot">本机缓存</span>
        <span>本章 {{ chapterPercent }}%</span>
        <span>{{ clockText }}</span>
      </span>
    </footer>

    <!-- Desktop WeRead-style Auto-Fading Floating Capsule Dock -->
    <aside
      class="floating-dock"
      :class="{ dimmed: dockDimmed && !showCatalog && !showSettings }"
      aria-label="阅读工具栏"
      @mouseenter="dockDimmed = false"
    >
      <button class="dock-btn" title="返回书架" aria-label="返回书架" @click="goBack">
        <ArrowLeft :size="18" :stroke-width="1.8" />
      </button>
      <button class="dock-btn" title="目录 (T)" aria-label="目录" @click="showCatalog = true">
        <List :size="18" :stroke-width="1.8" />
      </button>
      <button class="dock-btn" title="阅读设置 (S)" aria-label="阅读设置" @click="showSettings = true">
        <SlidersHorizontal :size="18" :stroke-width="1.8" />
      </button>
      <button
        class="dock-btn"
        :title="config.layoutMode === 'scroll' ? '切换双栏翻页' : '切换单栏滚动'"
        aria-label="切换阅读布局"
        @click="toggleLayoutMode"
      >
        <Columns2 v-if="config.layoutMode === 'scroll'" :size="18" :stroke-width="1.8" />
        <Rows3 v-else :size="18" :stroke-width="1.8" />
      </button>
      <button
        class="dock-btn"
        :title="reader.isDarkTheme ? '切换日间护眼 (D)' : '切换松烟夜读 (D)'"
        aria-label="昼夜切换"
        @click="toggleDayNight"
      >
        <Sun v-if="reader.isDarkTheme" :size="18" :stroke-width="1.8" />
        <Moon v-else :size="18" :stroke-width="1.8" />
      </button>
      <button
        class="dock-btn"
        title="与 WebDAV 同步最新进度"
        aria-label="同步进度"
        @click="syncCurrentBook"
      >
        <RefreshCw :size="17" :stroke-width="1.8" :class="{ spin: syncing }" />
      </button>
      <button class="dock-btn" title="全屏阅读 (F)" aria-label="全屏切换" @click="toggleFullscreen">
        <Minimize2 v-if="isFullscreen" :size="17" :stroke-width="1.8" />
        <Maximize2 v-else :size="17" :stroke-width="1.8" />
      </button>
    </aside>

    <!-- Mobile / Touch 3-zone Tap Overlays -->
    <Transition name="fade-overlay">
      <div v-if="mobileMenuOpen" class="mobile-top-bar">
        <button class="icon-btn" aria-label="返回书架" @click="goBack">
          <ArrowLeft :size="20" />
        </button>
        <div class="mobile-top-titles">
          <div class="m-book">{{ book?.name }}</div>
          <div class="m-ch">{{ activeChapterTitle }}</div>
        </div>
        <button class="icon-btn" aria-label="同步进度" @click="syncCurrentBook">
          <RefreshCw :size="18" :class="{ spin: syncing }" />
        </button>
      </div>
    </Transition>

    <Transition name="fade-overlay">
      <div v-if="mobileMenuOpen" class="mobile-bottom-bar">
        <div class="mobile-scrubber">
          <button
            class="scrub-btn"
            :disabled="currentIndex <= 0"
            @click="jumpToChapter(currentIndex - 1, 0)"
          >
            上一章
          </button>
          <input
            type="range"
            min="0"
            :max="Math.max(0, catalog.length - 1)"
            :value="currentIndex"
            @change="jumpToChapter(Number(($event.target as HTMLInputElement).value), 0)"
          />
          <button
            class="scrub-btn"
            :disabled="currentIndex >= catalog.length - 1"
            @click="jumpToChapter(currentIndex + 1, 0)"
          >
            下一章
          </button>
        </div>
        <div class="mobile-actions">
          <button class="m-act" @click="showCatalog = true; mobileMenuOpen = false">
            <List :size="19" />
            <span>目录</span>
          </button>
          <button class="m-act" @click="toggleDayNight">
            <Sun v-if="reader.isDarkTheme" :size="19" />
            <Moon v-else :size="19" />
            <span>{{ reader.isDarkTheme ? '日间' : '夜间' }}</span>
          </button>
          <button class="m-act" @click="toggleLayoutMode">
            <Columns2 v-if="config.layoutMode === 'scroll'" :size="19" />
            <Rows3 v-else :size="19" />
            <span>{{ config.layoutMode === 'scroll' ? '双栏' : '滚动' }}</span>
          </button>
          <button class="m-act" @click="showSettings = true; mobileMenuOpen = false">
            <SlidersHorizontal :size="19" />
            <span>设置</span>
          </button>
        </div>
      </div>
    </Transition>

    <!-- Drawers -->
    <CatalogDrawer
      :visible="showCatalog"
      :chapters="catalog"
      :current-index="currentIndex"
      :refreshing="refreshingCatalog"
      :cached-indices="localCachedIndices"
      :local-cached-count="currentLocalMeta?.cachedCount || localCachedIndices.size"
      :local-total="catalog.length || book?.totalChapterNum || 0"
      :local-bytes="currentLocalMeta?.totalBytes || 0"
      :local-syncing="isCurrentLocalSyncing"
      :local-sync-synced="currentLocalSyncProgress?.synced"
      :local-sync-total="currentLocalSyncProgress?.total"
      @close="showCatalog = false"
      @select="idx => jumpToChapter(idx, 0)"
      @refresh="refreshCatalog"
      @sync-local="syncCurrentBookToBrowser"
      @cancel-local="cancelCurrentBookBrowserSync"
      @clear-local="clearCurrentBookBrowserCache"
    />

    <ReadSettingsDrawer :visible="showSettings" @close="showSettings = false" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ArrowLeft,
  ChevronLeft,
  ChevronRight,
  Columns2,
  List,
  Maximize2,
  Minimize2,
  Moon,
  RefreshCw,
  Rows3,
  SlidersHorizontal,
  Sun,
} from 'lucide-vue-next'
import CatalogDrawer from '@/components/CatalogDrawer.vue'
import ReadSettingsDrawer from '@/components/ReadSettingsDrawer.vue'
import { api } from '@/api/client'
import { useLocalCacheStore } from '@/stores/localCache'
import { useReaderStore } from '@/stores/reader'
import { useToastStore } from '@/stores/toast'
import type { Book, BookChapter, BookProgress, ReaderWebChapter } from '@/types'
import {
  clearOfflineProgressEntry,
  getLocalCachedIndices,
  getLocalCatalog,
  getLocalChapter,
  queueOfflineProgress,
} from '@/utils/bookContentCache'
import { computeChapterPercent, paragraphAtPosition } from '@/utils/chapterProgress'

interface LoadedChapterBlock {
  index: number
  data: ReaderWebChapter
}

const route = useRoute()
const router = useRouter()
const localCache = useLocalCacheStore()
const reader = useReaderStore()
const toast = useToastStore()

const rootRef = ref<HTMLElement>()
const scrollViewportRef = ref<HTMLElement>()
const bottomSentinelRef = ref<HTMLElement>()
const spreadViewportRef = ref<HTMLElement>()
const spreadFlowRef = ref<HTMLElement>()

const config = computed(() => reader.config)
const bookUrl = computed(() => String(route.query.url || reader.currentBook?.bookUrl || ''))
const book = ref<Book | null>(reader.currentBook)
const catalog = ref<BookChapter[]>([])

const currentIndex = ref(0)
const currentPos = ref(0)
const loadedChapters = ref<LoadedChapterBlock[]>([])
const loadingInitial = ref(true)
const loadingMore = ref(false)
const loadError = ref('')

const showCatalog = ref(false)
const showSettings = ref(false)
const refreshingCatalog = ref(false)
const syncing = ref(false)
const syncBadgeText = ref('')
const localCachedIndices = ref<Set<number>>(new Set())
const currentLocalMeta = computed(() => localCache.getBookMeta(bookUrl.value))
const currentLocalSyncProgress = computed(() => localCache.activeSyncs[bookUrl.value] || null)
const isCurrentLocalSyncing = computed(() => localCache.isSyncing(bookUrl.value))
const activeChapterLocalCached = computed(() => localCachedIndices.value.has(currentIndex.value))
const dockDimmed = ref(false)
const mobileMenuOpen = ref(false)
const isFullscreen = ref(false)
const viewportWidth = ref(typeof window !== 'undefined' ? window.innerWidth : 1280)
const clockText = ref('')

// Column pagination state
const spreadPage = ref(0)
const spreadTotalPages = ref(1)
const spreadStride = ref(800)

const isWideScreen = computed(() => viewportWidth.value >= 960)
const isColumnsActive = computed(() => config.value.layoutMode === 'columns')

const activeChapterData = computed<ReaderWebChapter | null>(() => {
  return loadedChapters.value.find(c => c.index === currentIndex.value)?.data || loadedChapters.value[0]?.data || null
})

const activeChapterTitle = computed(() => {
  return (
    activeChapterData.value?.title ||
    catalog.value[currentIndex.value]?.title ||
    book.value?.durChapterTitle ||
    `第 ${currentIndex.value + 1} 章`
  )
})

const firstLoadedIndex = computed(() => loadedChapters.value[0]?.index ?? currentIndex.value)
const lastLoadedIndex = computed(
  () => loadedChapters.value[loadedChapters.value.length - 1]?.index ?? currentIndex.value,
)

const chapterPercent = computed(() => {
  const ch = activeChapterData.value
  if (!ch) return 0
  if (isColumnsActive.value && spreadTotalPages.value > 1) {
    return Math.round(((spreadPage.value + 1) / spreadTotalPages.value) * 100)
  }
  return computeChapterPercent(ch.characterCount, currentPos.value)
})

const overallPercent = computed(() => {
  const total = Math.max(1, catalog.value.length)
  const chapterFrac = chapterPercent.value / 100
  return Math.min(100, Math.round(((currentIndex.value + chapterFrac) / total) * 100))
})

const customThemeVars = computed(() => {
  if (config.value.themeId !== 'custom') return {}
  return {
    '--reader-outer-bg': config.value.customBg,
    '--reader-page-bg': config.value.customPageBg,
    '--reader-text': config.value.customText,
    '--reader-muted': config.value.customText,
    '--reader-border': 'rgba(128,128,128,0.16)',
    '--reader-dock-bg': config.value.customPageBg,
    '--reader-progress': 'var(--md-primary)',
  }
})

// Simple chapter cache so back/forth jumps feel instantaneous
const chapterCache = new Map<number, ReaderWebChapter>()
let fetchController: AbortController | null = null
let dockTimer: number | undefined
let saveTimer: number | undefined
let autoScrollRaf: number | undefined
let clockTimer: number | undefined
let heartbeatTimer: number | undefined
let heartbeatLastTs = Date.now()
let infiniteObserver: IntersectionObserver | null = null
let lastSavedSig = ''
let isRestoringScroll = false

function rewriteParagraphHtml(html: string): string {
  if (!html || !html.includes('<img')) return html
  return html.replace(/<img([^>]*?)\ssrc="([^"]+)"([^>]*)>/gi, (_m, pre, src, post) => {
    const safeSrc = src.startsWith('/image?') || src.startsWith('data:')
      ? src
      : api.getProxyImageUrl(bookUrl.value, src)
    return `<img${pre} src="${safeSrc}" loading="lazy"${post}>`
  })
}

function buildProgressPayload(): BookProgress | null {
  if (!book.value) return null
  return {
    url: book.value.bookUrl,
    name: book.value.name,
    author: book.value.author || '',
    durChapterIndex: currentIndex.value,
    durChapterPos: currentPos.value,
    durChapterTime: Date.now(),
    durChapterTitle: activeChapterTitle.value,
  }
}

function scheduleSaveProgress(immediate = false) {
  const payload = buildProgressPayload()
  if (!payload) return
  const sig = `${payload.durChapterIndex}:${payload.durChapterPos}`
  if (sig === lastSavedSig && !immediate) return

  reader.updateBookProgressInShelf(
    bookUrl.value,
    payload.durChapterIndex,
    payload.durChapterPos,
    payload.durChapterTitle,
  )

  const commit = async () => {
    const p = buildProgressPayload()
    if (!p) return
    lastSavedSig = `${p.durChapterIndex}:${p.durChapterPos}`
    try {
      await api.saveBookProgress(p)
      clearOfflineProgressEntry(p.url || `${p.name}|${p.author}`)
      syncBadgeText.value = '已保存'
      window.setTimeout(() => {
        if (syncBadgeText.value === '已保存') syncBadgeText.value = ''
      }, 2000)
    } catch {
      queueOfflineProgress(p)
      syncBadgeText.value = '离线暂存'
    }
  }

  window.clearTimeout(saveTimer)
  if (immediate) {
    commit()
  } else {
    saveTimer = window.setTimeout(commit, 900)
  }
}

function flushBeaconProgress() {
  const payload = buildProgressPayload()
  if (payload) api.saveBookProgressWithBeacon(payload)
  const delta = Date.now() - heartbeatLastTs
  if (document.visibilityState === 'visible' && delta >= 3000) {
    heartbeatLastTs = Date.now()
    api.sendReadingHeartbeatBeacon(Math.min(delta, 120_000), bookUrl.value)
  }
}

function sendHeartbeatTick() {
  if (document.visibilityState !== 'visible') {
    heartbeatLastTs = Date.now()
    return
  }
  const now = Date.now()
  const delta = now - heartbeatLastTs
  heartbeatLastTs = now
  if (delta >= 3000) {
    api.sendReadingHeartbeat(Math.min(delta, 120_000), bookUrl.value).catch(() => {})
  }
}

async function refreshLocalIndices() {
  if (!bookUrl.value) return
  localCachedIndices.value = await getLocalCachedIndices(bookUrl.value)
}

async function fetchChapter(index: number, signal?: AbortSignal): Promise<ReaderWebChapter> {
  const cached = chapterCache.get(index)
  if (cached) return cached

  // 1. Check persistent browser IndexedDB cache first (instant & offline-ready)
  if (localCache.prefs.enabled) {
    const local = await getLocalChapter(bookUrl.value, index)
    if (local) {
      chapterCache.set(index, local)
      if (!localCachedIndices.value.has(index)) {
        const nextSet = new Set(localCachedIndices.value)
        nextSet.add(index)
        localCachedIndices.value = nextSet
      }
      return local
    }
  }

  // 2. Fallback to server (which itself serves from server disk cache with X-Legado-Cache: HIT)
  const res = await api.getBookContent(bookUrl.value, index, signal)
  if (!res.isSuccess || !res.data) {
    throw new Error(res.errorMsg || '加载章节正文失败')
  }
  chapterCache.set(index, res.data)

  // 3. Persist chapter copy into browser IndexedDB
  if (localCache.prefs.enabled) {
    const nextSet = new Set(localCachedIndices.value)
    nextSet.add(index)
    localCachedIndices.value = nextSet
    void localCache.recordChapter(
      bookUrl.value,
      book.value?.name || '',
      index,
      res.data,
      catalog.value.length || book.value?.totalChapterNum || 0,
    )
  }
  return res.data
}

function prefetchNext(index: number) {
  for (let offset = 1; offset <= 2; offset++) {
    const next = index + offset
    if (next < catalog.value.length && !chapterCache.has(next)) {
      fetchChapter(next).catch(() => {})
    }
  }
}

async function syncCurrentBookToBrowser() {
  if (!book.value) return
  try {
    const res = await localCache.syncBookToBrowser(book.value, { catalog: catalog.value })
    await refreshLocalIndices()
    if (res.cancelled) {
      toast.show('已停止同步到浏览器本地')
    } else if (res.cachedCount === 0) {
      toast.show('服务端暂未缓存本书章节，请先在书架触发服务端缓存')
    } else if (res.addedCount > 0) {
      toast.show(`已保存到浏览器本地（共 ${res.cachedCount} 章，新增 ${res.addedCount} 章）`)
    } else {
      toast.show(`浏览器本地已是最新（共 ${res.cachedCount} 章）`)
    }
  } catch {
    toast.error('同步到浏览器本地失败')
  }
}

function cancelCurrentBookBrowserSync() {
  if (!bookUrl.value) return
  localCache.cancelSync(bookUrl.value)
}

async function clearCurrentBookBrowserCache() {
  if (!bookUrl.value) return
  if (!window.confirm(`确定清空《${book.value?.name || '本书'}》在当前浏览器的离线章节缓存吗？`)) return
  await localCache.clearBook(bookUrl.value)
  chapterCache.clear()
  localCachedIndices.value = new Set()
  toast.show('已清空本书的浏览器本地缓存')
}

async function jumpToChapter(index: number, targetPos = 0, landOnLastSpread = false) {
  if (catalog.value.length > 0) {
    index = Math.min(Math.max(0, index), catalog.value.length - 1)
  } else {
    index = Math.max(0, index)
  }

  fetchController?.abort()
  fetchController = new AbortController()
  loadingInitial.value = true
  loadError.value = ''
  currentIndex.value = index
  currentPos.value = Math.max(0, targetPos)

  try {
    const data = await fetchChapter(index, fetchController.signal)
    loadedChapters.value = [{ index, data }]
    loadingInitial.value = false
    await nextTick()

    if (isColumnsActive.value) {
      await recalcSpreadMetrics(targetPos, landOnLastSpread)
    } else {
      restoreScrollPosition(index, targetPos, data)
      setupInfiniteObserver()
    }

    scheduleSaveProgress(true)
    prefetchNext(index)
  } catch (e: any) {
    if (e?.name === 'CanceledError' || e?.name === 'AbortError') return
    loadingInitial.value = false
    loadError.value = e?.message || '章节加载失败'
  }
}

function restoreScrollPosition(index: number, pos: number, data: ReaderWebChapter) {
  isRestoringScroll = true
  const pIdx = paragraphAtPosition(data.paragraphs, pos)
  if (pos <= 0 || pIdx <= 0) {
    window.scrollTo({ top: 0, behavior: 'instant' as ScrollBehavior })
  } else {
    const el = document.querySelector(`[data-ch-idx="${index}"][data-p-idx="${pIdx}"]`)
    if (el instanceof HTMLElement) {
      const rect = el.getBoundingClientRect()
      window.scrollTo({
        top: Math.max(0, window.scrollY + rect.top - 72),
        behavior: 'instant' as ScrollBehavior,
      })
    }
  }
  window.setTimeout(() => {
    isRestoringScroll = false
  }, 160)
}

async function appendNextChapter() {
  if (
    isColumnsActive.value ||
    !config.value.infiniteLoading ||
    loadingMore.value ||
    loadingInitial.value
  ) {
    return
  }
  const nextIdx = lastLoadedIndex.value + 1
  if (nextIdx >= catalog.value.length) return
  loadingMore.value = true
  try {
    const data = await fetchChapter(nextIdx)
    if (!loadedChapters.value.some(b => b.index === nextIdx)) {
      loadedChapters.value.push({ index: nextIdx, data })
      // Cap DOM to 5 chapters max to stay silky smooth
      if (loadedChapters.value.length > 5) {
        loadedChapters.value.shift()
      }
      prefetchNext(nextIdx)
    }
  } catch {
    // user can still click Next Chapter button
  } finally {
    loadingMore.value = false
  }
}

function setupInfiniteObserver() {
  infiniteObserver?.disconnect()
  if (isColumnsActive.value || !config.value.infiniteLoading || !bottomSentinelRef.value) return
  infiniteObserver = new IntersectionObserver(
    entries => {
      if (entries.some(e => e.isIntersecting)) {
        appendNextChapter()
      }
    },
    { rootMargin: '600px 0px' },
  )
  infiniteObserver.observe(bottomSentinelRef.value)
}

function onWindowScroll() {
  if (isColumnsActive.value || isRestoringScroll || loadingInitial.value) return
  const paras = document.querySelectorAll<HTMLElement>('.reader-para[data-ch-idx]')
  if (paras.length === 0) return

  const anchorY = 104
  let best: HTMLElement | null = null
  for (let i = 0; i < paras.length; i++) {
    const el = paras[i]
    const rect = el.getBoundingClientRect()
    if (rect.bottom >= anchorY) {
      best = el
      break
    }
  }
  if (!best) best = paras[paras.length - 1]
  const chIdx = Number(best.dataset.chIdx)
  const startPos = Number(best.dataset.start || '0')
  if (!Number.isNaN(chIdx)) {
    const changed = chIdx !== currentIndex.value || startPos !== currentPos.value
    currentIndex.value = chIdx
    currentPos.value = startPos
    if (changed) scheduleSaveProgress(false)
  }
}

// Column spread metrics & exact UTF-16 position sync
async function recalcSpreadMetrics(restorePos?: number, landOnLast = false) {
  await nextTick()
  const vp = spreadViewportRef.value
  const flow = spreadFlowRef.value
  if (!vp || !flow) return

  const gap = isWideScreen.value ? 68 : 32
  const vpWidth = vp.clientWidth
  const stride = vpWidth + gap
  spreadStride.value = stride

  // Reset transform briefly to measure true scrollWidth accurately
  const totalWidth = flow.scrollWidth
  const pages = Math.max(1, Math.ceil((totalWidth + gap) / Math.max(1, stride)))
  spreadTotalPages.value = pages

  if (landOnLast) {
    spreadPage.value = pages - 1
    updateColumnProgressFromVisibleParagraph()
    return
  }

  if (restorePos !== undefined && activeChapterData.value) {
    const pIdx = paragraphAtPosition(activeChapterData.value.paragraphs, restorePos)
    const pEl = flow.querySelector<HTMLElement>(`[data-p-idx="${Math.max(0, pIdx)}"]`)
    if (pEl) {
      const targetPage = Math.floor(pEl.offsetLeft / Math.max(1, stride))
      spreadPage.value = Math.min(Math.max(0, targetPage), pages - 1)
    } else {
      spreadPage.value = 0
    }
  } else {
    spreadPage.value = Math.min(spreadPage.value, pages - 1)
  }
  updateColumnProgressFromVisibleParagraph()
}

function updateColumnProgressFromVisibleParagraph() {
  const flow = spreadFlowRef.value
  if (!flow) return
  const pageLeft = spreadPage.value * spreadStride.value - 8
  const paras = flow.querySelectorAll<HTMLElement>('.reader-para[data-start]')
  for (let i = 0; i < paras.length; i++) {
    const el = paras[i]
    if (el.offsetLeft >= pageLeft) {
      const start = Number(el.dataset.start || '0')
      if (start !== currentPos.value) {
        currentPos.value = start
        scheduleSaveProgress(false)
      }
      return
    }
  }
}

function nextSpreadPage() {
  if (spreadPage.value < spreadTotalPages.value - 1) {
    spreadPage.value += 1
    updateColumnProgressFromVisibleParagraph()
  } else if (currentIndex.value < catalog.value.length - 1) {
    jumpToChapter(currentIndex.value + 1, 0, false)
  } else {
    toast.show('已是最后一页')
  }
}

function prevSpreadPage() {
  if (spreadPage.value > 0) {
    spreadPage.value -= 1
    updateColumnProgressFromVisibleParagraph()
  } else if (currentIndex.value > 0) {
    jumpToChapter(currentIndex.value - 1, 0, true)
  } else {
    toast.show('已是第一页')
  }
}

function onCanvasClick(e: MouseEvent) {
  const sel = window.getSelection()?.toString()
  if (sel) return
  if (viewportWidth.value <= 768) {
    const ratio = e.clientX / Math.max(1, viewportWidth.value)
    if (ratio > 0.32 && ratio < 0.68) {
      mobileMenuOpen.value = !mobileMenuOpen.value
    } else if (ratio >= 0.68) {
      window.scrollBy({ top: window.innerHeight * 0.85, behavior: 'smooth' })
    } else {
      window.scrollBy({ top: -window.innerHeight * 0.85, behavior: 'smooth' })
    }
  }
}

function onColumnsClick(e: MouseEvent) {
  const sel = window.getSelection()?.toString()
  if (sel) return
  const ratio = e.clientX / Math.max(1, viewportWidth.value)
  if (ratio < 0.3) {
    prevSpreadPage()
  } else if (ratio > 0.7) {
    nextSpreadPage()
  } else if (viewportWidth.value <= 960) {
    mobileMenuOpen.value = !mobileMenuOpen.value
  }
}

function toggleLayoutMode() {
  const target = config.value.layoutMode === 'scroll' ? 'columns' : 'scroll'
  reader.updateConfig({ layoutMode: target })
}

function toggleDayNight() {
  reader.updateConfig({
    themeId: reader.isDarkTheme ? 'parchment' : 'charcoal',
  })
}

async function toggleFullscreen() {
  try {
    if (!document.fullscreenElement) {
      await document.documentElement.requestFullscreen()
      isFullscreen.value = true
    } else {
      await document.exitFullscreen()
      isFullscreen.value = false
    }
  } catch {
    // ignore unsupported browsers
  }
}

function wakeDock() {
  dockDimmed.value = false
  window.clearTimeout(dockTimer)
  dockTimer = window.setTimeout(() => {
    dockDimmed.value = true
  }, 2500)
}

async function refreshCatalog() {
  refreshingCatalog.value = true
  try {
    const res = await api.refreshToc(bookUrl.value)
    if (res.isSuccess && Array.isArray(res.data)) {
      catalog.value = res.data
      reader.catalog = res.data
      if (localCache.prefs.enabled && book.value) {
        void localCache.recordCatalog(book.value.bookUrl, book.value.name, res.data)
      }
      toast.show(`目录已刷新，共 ${res.data.length} 章`)
    } else {
      toast.error(res.errorMsg || '刷新目录失败')
    }
  } catch {
    toast.error('刷新目录失败')
  } finally {
    refreshingCatalog.value = false
  }
}

async function syncCurrentBook() {
  syncing.value = true
  try {
    const pull = await api.pullProgress(true)
    await reader.loadShelf()
    const fresh = reader.shelf.find(b => b.bookUrl === bookUrl.value)
    if (fresh) {
      book.value = fresh
      reader.currentBook = fresh
      if (
        fresh.durChapterIndex !== currentIndex.value ||
        Math.abs((fresh.durChapterPos || 0) - currentPos.value) > 40
      ) {
        toast.show(`已同步最新进度：${fresh.durChapterTitle || `第 ${fresh.durChapterIndex + 1} 章`}`)
        await jumpToChapter(fresh.durChapterIndex, fresh.durChapterPos || 0)
      } else {
        await api.pushProgress()
        toast.show(pull.data?.message || '阅读进度已是最新')
      }
    }
  } catch {
    toast.error('同步进度失败')
  } finally {
    syncing.value = false
  }
}

function goBack() {
  scheduleSaveProgress(true)
  sendHeartbeatTick()
  if (window.history.length > 1) {
    router.back()
  } else {
    router.push('/bookshelf')
  }
}

// Keyboard navigation
function onKeydown(e: KeyboardEvent) {
  if (e.target instanceof HTMLInputElement || e.target instanceof HTMLTextAreaElement) return
  if (e.key === 'Escape') {
    if (showCatalog.value) showCatalog.value = false
    else if (showSettings.value) showSettings.value = false
    else if (mobileMenuOpen.value) mobileMenuOpen.value = false
    return
  }
  if (showCatalog.value || showSettings.value) return

  if (e.key === 'ArrowRight' || e.key === 'PageDown') {
    e.preventDefault()
    if (isColumnsActive.value) nextSpreadPage()
    else if (currentIndex.value < catalog.value.length - 1) jumpToChapter(currentIndex.value + 1, 0)
  } else if (e.key === 'ArrowLeft' || e.key === 'PageUp') {
    e.preventDefault()
    if (isColumnsActive.value) prevSpreadPage()
    else if (currentIndex.value > 0) jumpToChapter(currentIndex.value - 1, 0)
  } else if (e.key === ' ') {
    e.preventDefault()
    if (isColumnsActive.value) nextSpreadPage()
    else window.scrollBy({ top: window.innerHeight * 0.85, behavior: 'smooth' })
  } else if (e.key.toLowerCase() === 't') {
    showCatalog.value = !showCatalog.value
  } else if (e.key.toLowerCase() === 's') {
    showSettings.value = !showSettings.value
  } else if (e.key.toLowerCase() === 'd') {
    toggleDayNight()
  } else if (e.key.toLowerCase() === 'f') {
    toggleFullscreen()
  }
}

// Auto-scroll loop
let lastFrameTs = 0
function runAutoScroll(ts: number) {
  if (!config.value.autoPage || isColumnsActive.value || showCatalog.value || showSettings.value) {
    lastFrameTs = 0
    return
  }
  if (lastFrameTs > 0) {
    const dt = (ts - lastFrameTs) / 1000
    const pxPerSec = window.innerHeight / Math.max(3, config.value.autoPageSpeed)
    window.scrollBy(0, pxPerSec * dt)
  }
  lastFrameTs = ts
  autoScrollRaf = requestAnimationFrame(runAutoScroll)
}

watch(
  () => [
    config.value.layoutMode,
    config.value.fontSize,
    config.value.lineHeight,
    config.value.paragraphSpacing,
    config.value.letterSpacing,
    config.value.fontId,
    config.value.indent,
    viewportWidth.value,
  ],
  async () => {
    if (loadingInitial.value) return
    if (isColumnsActive.value) {
      // Keep only active chapter in columns mode
      const active = activeChapterData.value
      if (active) {
        loadedChapters.value = [{ index: currentIndex.value, data: active }]
      }
      await recalcSpreadMetrics(currentPos.value, false)
    } else {
      await nextTick()
      if (activeChapterData.value) {
        restoreScrollPosition(currentIndex.value, currentPos.value, activeChapterData.value)
      }
      setupInfiniteObserver()
    }
  },
)

watch(
  () => [config.value.autoPage, config.value.layoutMode, showCatalog.value, showSettings.value],
  () => {
    if (autoScrollRaf) cancelAnimationFrame(autoScrollRaf)
    lastFrameTs = 0
    if (config.value.autoPage && !isColumnsActive.value && !showCatalog.value && !showSettings.value) {
      autoScrollRaf = requestAnimationFrame(runAutoScroll)
    }
  },
)

function updateClock() {
  const now = new Date()
  clockText.value = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`
}

function onResize() {
  viewportWidth.value = window.innerWidth
}

function onVisibilityChange() {
  if (document.visibilityState === 'hidden') {
    flushBeaconProgress()
  } else {
    heartbeatLastTs = Date.now()
  }
}

async function initReader() {
  if (!bookUrl.value) {
    router.replace('/')
    return
  }
  loadingInitial.value = true
  loadError.value = ''

  if (reader.shelf.length === 0) {
    await reader.loadShelf().catch(() => {})
  }
  const found = reader.shelf.find(b => b.bookUrl === bookUrl.value) || reader.currentBook
  if (!found) {
    loadError.value = '未在书架中找到该书籍'
    loadingInitial.value = false
    return
  }
  book.value = found
  reader.currentBook = found
  void localCache.init()
  void refreshLocalIndices()

  // Hydrate catalog immediately from browser IndexedDB if available (supports instant open & offline reading)
  let hydratedCatalogFromLocal = false
  if (localCache.prefs.enabled) {
    const localCat = await getLocalCatalog(found.bookUrl)
    if (localCat && localCat.length > 0) {
      catalog.value = localCat
      reader.catalog = localCat
      hydratedCatalogFromLocal = true
    }
  }

  const refreshCatalogFromServer = async () => {
    try {
      const chRes = await api.getChapterList(found.bookUrl)
      if (chRes.isSuccess && Array.isArray(chRes.data) && chRes.data.length > 0) {
        catalog.value = chRes.data
        reader.catalog = chRes.data
        if (localCache.prefs.enabled) {
          void localCache.recordCatalog(found.bookUrl, found.name, chRes.data)
        }
      }
    } catch {
      // Offline or transient error: rely on local catalog if hydrated
    }
  }

  if (hydratedCatalogFromLocal) {
    void refreshCatalogFromServer()
  } else {
    await refreshCatalogFromServer()
  }

  await jumpToChapter(found.durChapterIndex || 0, found.durChapterPos || 0)

  // Background batch sync of server-cached chapters into browser IndexedDB
  if (localCache.prefs.enabled && localCache.prefs.autoSyncCurrentBook) {
    void localCache
      .syncBookToBrowser(found, { catalog: catalog.value })
      .then(() => refreshLocalIndices())
      .catch(() => {})
  }
}

onMounted(() => {
  updateClock()
  clockTimer = window.setInterval(updateClock, 30_000)
  heartbeatLastTs = Date.now()
  heartbeatTimer = window.setInterval(sendHeartbeatTick, 30_000)
  wakeDock()
  window.addEventListener('scroll', onWindowScroll, { passive: true })
  window.addEventListener('resize', onResize)
  window.addEventListener('keydown', onKeydown)
  window.addEventListener('pagehide', flushBeaconProgress)
  window.addEventListener('beforeunload', flushBeaconProgress)
  document.addEventListener('visibilitychange', onVisibilityChange)
  initReader()
})

onBeforeUnmount(() => {
  flushBeaconProgress()
  fetchController?.abort()
  infiniteObserver?.disconnect()
  if (autoScrollRaf) cancelAnimationFrame(autoScrollRaf)
  window.clearTimeout(dockTimer)
  window.clearTimeout(saveTimer)
  window.clearInterval(clockTimer)
  window.clearInterval(heartbeatTimer)
  window.removeEventListener('scroll', onWindowScroll)
  window.removeEventListener('resize', onResize)
  window.removeEventListener('keydown', onKeydown)
  window.removeEventListener('pagehide', flushBeaconProgress)
  window.removeEventListener('beforeunload', flushBeaconProgress)
  document.removeEventListener('visibilitychange', onVisibilityChange)
})
</script>

<style scoped>
.reader-root {
  min-height: 100vh;
  background-color: var(--reader-outer-bg);
  color: var(--reader-text);
  transition: background-color 240ms var(--ease-standard), color 240ms var(--ease-standard);
}

.reader-root.is-columns {
  height: 100vh;
  overflow: hidden;
}

.progress-hairline {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  height: 2px;
  z-index: 400;
  background: transparent;
}

.progress-hairline-fill {
  height: 100%;
  background: var(--reader-progress);
  transition: width 240ms var(--ease-standard);
}

.reader-top-whisper,
.reader-bottom-whisper {
  position: fixed;
  left: 0;
  right: 0;
  height: 36px;
  padding: 0 28px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: var(--reader-muted);
  opacity: 0.72;
  pointer-events: none;
  z-index: 120;
}

.reader-top-whisper {
  top: 2px;
}

.reader-bottom-whisper {
  bottom: 0;
}

.whisper-book,
.whisper-chapter {
  max-width: 45%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.whisper-right {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  font-variant-numeric: tabular-nums;
}

.sync-dot {
  color: var(--reader-progress);
  font-weight: 500;
}

/* Mode A: Single-Column Scroll */
.scroll-canvas {
  min-height: 100vh;
  padding: 44px 20px 80px;
}

.reading-sheet {
  margin: 0 auto;
  min-height: calc(100vh - 124px);
  padding: clamp(32px, 5vw, 60px) clamp(22px, 6vw, 72px) 64px;
  background-color: var(--reader-page-bg);
  border-radius: 14px;
  border: 1px solid var(--reader-border);
  box-shadow: 0 8px 34px rgba(0, 0, 0, 0.04);
  transition: background-color 240ms var(--ease-standard), max-width 200ms var(--ease-standard);
}

.chapter-heading {
  margin: 0 0 1.4em;
  font-size: 1.45em;
  font-weight: 600;
  line-height: 1.38;
  letter-spacing: 0.02em;
  color: var(--reader-text);
}

.chapter-paragraphs .reader-para,
.spread-flow .reader-para {
  margin: 0 0 var(--para-gap, 0.85em);
  word-break: break-word;
  overflow-wrap: anywhere;
}

.is-indent .reader-para {
  text-indent: 2em;
}

.is-justify .reader-para {
  text-align: justify;
  text-justify: inter-ideograph;
}

.chapter-paragraphs :deep(img),
.spread-flow :deep(img) {
  display: block;
  max-width: 100%;
  height: auto;
  margin: 1.1em auto;
  border-radius: 8px;
}

.chapter-divider {
  display: flex;
  align-items: center;
  gap: 14px;
  margin: 48px 0 56px;
  color: var(--reader-muted);
  opacity: 0.6;
}

.chapter-divider span {
  flex: 1;
  height: 1px;
  background: var(--reader-border);
}

.chapter-divider small {
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.chapter-footer-nav {
  padding-top: 12px;
}

.loading-more {
  text-align: center;
  font-size: 13.5px;
  color: var(--reader-muted);
  margin-bottom: 18px;
}

.chapter-nav-btns {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
}

.nav-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 40px;
  padding: 0 20px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--reader-border);
  background: var(--reader-outer-bg);
  color: var(--reader-text);
  font-size: 14px;
  font-weight: 500;
}

.nav-pill.primary {
  background: var(--reader-progress);
  color: #fff;
  border-color: transparent;
}

.nav-pill:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

/* Mode B: Dual-Column Paginated Spread */
.columns-canvas {
  position: relative;
  height: 100vh;
  padding: 44px 56px 46px;
  display: flex;
  align-items: stretch;
  justify-content: center;
}

.spread-frame {
  width: 100%;
  max-width: 1240px;
  height: 100%;
  background-color: var(--reader-page-bg);
  border-radius: 16px;
  border: 1px solid var(--reader-border);
  box-shadow: 0 12px 42px rgba(0, 0, 0, 0.06);
  padding: 36px 52px;
  overflow: hidden;
  position: relative;
}

.spread-viewport {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
}

.book-fold-crease {
  pointer-events: none;
  position: absolute;
  top: -12px;
  bottom: -12px;
  left: 50%;
  width: 34px;
  transform: translateX(-50%);
  z-index: 4;
  background: linear-gradient(
    90deg,
    transparent 0%,
    rgba(0, 0, 0, 0.03) 44%,
    rgba(0, 0, 0, 0.07) 50%,
    rgba(0, 0, 0, 0.03) 56%,
    transparent 100%
  );
}

.spread-flow {
  height: 100%;
  column-count: var(--col-count, 2);
  column-gap: var(--col-gap, 68px);
  column-fill: auto;
  transition: transform 240ms var(--ease-standard);
}

.spread-heading {
  margin-top: 0;
  break-after: avoid;
}

.spread-arrow {
  position: fixed;
  top: 50%;
  transform: translateY(-50%);
  width: 42px;
  height: 68px;
  border-radius: 14px;
  border: 1px solid var(--reader-border);
  background: var(--reader-dock-bg);
  color: var(--reader-muted);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  opacity: 0.32;
  transition: opacity 180ms, color 180ms;
}

.spread-arrow:hover {
  opacity: 0.96;
  color: var(--reader-text);
}

.spread-arrow.left {
  left: 10px;
}

.spread-arrow.right {
  right: 78px;
}

/* WeRead-style Auto-Fading Floating Capsule Dock */
.floating-dock {
  position: fixed;
  right: 20px;
  top: 50%;
  transform: translateY(-50%);
  z-index: 300;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 8px 6px;
  border-radius: 999px;
  background: var(--reader-dock-bg);
  border: 1px solid var(--reader-border);
  backdrop-filter: blur(12px);
  box-shadow: 0 8px 28px rgba(0, 0, 0, 0.09);
  transition: opacity 280ms var(--ease-standard);
}

.floating-dock.dimmed {
  opacity: 0.2;
}

.dock-btn {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  border: none;
  background: transparent;
  color: var(--reader-text);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 150ms, color 150ms;
}

.dock-btn:hover {
  background: var(--reader-border);
  color: var(--reader-progress);
}

/* Loading & Error states */
.state-box {
  height: 55vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 14px;
  color: var(--reader-muted);
}

.loader-ring {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: 2.5px solid var(--reader-border);
  border-top-color: var(--reader-progress);
  animation: spin 0.8s linear infinite;
}

.err-text {
  margin: 0;
  font-size: 14.5px;
}

/* Mobile Tap Overlays */
.mobile-top-bar {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  z-index: 500;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 10px;
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
  border-bottom: 1px solid var(--md-outline-variant);
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.12);
}

.mobile-top-titles {
  flex: 1;
  min-width: 0;
}

.m-book {
  font-size: 14.5px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.m-ch {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mobile-bottom-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 500;
  padding: 12px 16px calc(12px + env(safe-area-inset-bottom, 0px));
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
  border-top: 1px solid var(--md-outline-variant);
  box-shadow: 0 -6px 24px rgba(0, 0, 0, 0.12);
}

.mobile-scrubber {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.mobile-scrubber input[type='range'] {
  flex: 1;
  accent-color: var(--md-primary);
}

.scrub-btn {
  border: none;
  background: transparent;
  font-size: 13px;
  font-weight: 500;
  color: var(--md-on-surface);
}

.scrub-btn:disabled {
  opacity: 0.4;
}

.mobile-actions {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 4px;
}

.m-act {
  border: none;
  background: transparent;
  color: var(--md-on-surface);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 6px 0;
  font-size: 11.5px;
}

.fade-overlay-enter-active,
.fade-overlay-leave-active {
  transition: opacity 180ms var(--ease-standard), transform 180ms var(--ease-standard);
}
.fade-overlay-enter-from,
.fade-overlay-leave-to {
  opacity: 0;
}

.spin {
  animation: spin 0.9s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 768px) {
  .scroll-canvas {
    padding: 36px 0 48px;
  }
  .reading-sheet {
    border-radius: 0;
    border-left: none;
    border-right: none;
    box-shadow: none;
    padding: 20px 18px 40px;
  }
  .columns-canvas {
    padding: 38px 10px 38px;
  }
  .spread-frame {
    padding: 18px 18px;
    border-radius: 10px;
  }
  .floating-dock,
  .spread-arrow {
    display: none;
  }
  .reader-top-whisper,
  .reader-bottom-whisper {
    padding: 0 16px;
  }
}
</style>
