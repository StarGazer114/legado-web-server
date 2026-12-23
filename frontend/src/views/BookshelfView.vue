<template>
  <div class="shelf-page">
    <!-- Top sticky header with search & tools -->
    <header class="shelf-header">
      <div class="search-wrap">
        <Search :size="17" class="search-ico" />
        <input
          ref="searchInputRef"
          v-model="searchQuery"
          class="search-field"
          type="search"
          placeholder="筛选书架，或按 Enter 全网搜书… (⌘K)"
          @keydown.enter.prevent="startOnlineSearch"
          @keydown.esc="clearSearch"
        />
        <button
          v-if="searchQuery.trim()"
          class="search-action"
          title="全网搜索"
          @click="startOnlineSearch"
        >
          <Globe :size="15" />
          <span>搜书</span>
        </button>
      </div>

      <div class="header-actions">
        <button
          class="btn btn-tonal sync-btn"
          :disabled="syncing"
          title="从 WebDAV 同步 Android 端阅读进度"
          @click="syncNow"
        >
          <RefreshCw :size="16" :class="{ spin: syncing }" />
          <span class="hide-sm">{{ syncing ? '同步中' : '同步进度' }}</span>
        </button>

        <!-- MD3 Palette Popover Trigger -->
        <div class="palette-wrap">
          <button
            class="icon-btn"
            title="MD3 主题色与莫奈取色"
            aria-label="主题色设置"
            @click="showPaletteMenu = !showPaletteMenu"
          >
            <Palette :size="19" :stroke-width="1.75" />
          </button>
          <div v-if="showPaletteMenu" class="palette-popover surface-card">
            <div class="pop-title">MD3 主题色调</div>
            <div class="seed-row">
              <button
                v-for="p in MD3_SEED_PRESETS"
                :key="p.hex"
                class="seed-dot"
                :class="{ active: app.seedHex === p.hex }"
                :style="{ background: p.hex }"
                :title="p.name"
                @click="app.seedHex = p.hex"
              />
            </div>
            <label class="monet-toggle">
              <input v-model="app.monetCoverEnabled" type="checkbox" />
              <span>随最近阅读封面自动取色（Monet）</span>
            </label>
          </div>
        </div>

        <select v-model.number="app.shelfSort" class="sort-select" aria-label="书架排序">
          <option :value="0">最近阅读</option>
          <option :value="1">最近更新</option>
          <option :value="2">按书名</option>
          <option :value="3">手动排序</option>
        </select>

        <div class="view-toggle" role="group" aria-label="视图切换">
          <button
            :class="{ active: app.shelfView === 'grid' }"
            title="封面网格"
            aria-label="封面网格"
            @click="app.shelfView = 'grid'"
          >
            <LayoutGrid :size="17" />
          </button>
          <button
            :class="{ active: app.shelfView === 'list' }"
            title="列表详情"
            aria-label="列表详情"
            @click="app.shelfView = 'list'"
          >
            <List :size="17" />
          </button>
        </div>
      </div>
    </header>

    <!-- Online WS Search Results Drawer -->
    <section v-if="onlineSearchOpen" class="online-panel surface-card">
      <div class="online-head">
        <div class="online-title">
          <Sparkles :size="16" />
          <span>全网搜书：“{{ onlineKeyword }}”</span>
          <span class="online-count">{{ onlineResults.length }} 条结果</span>
          <span v-if="onlineSearching" class="online-status">搜索中…</span>
        </div>
        <div class="online-controls">
          <button v-if="onlineSearching" class="btn btn-outlined btn-sm" @click="stopOnlineSearch">
            停止搜索
          </button>
          <button class="icon-btn" aria-label="关闭搜索结果" @click="closeOnlineSearch">
            <X :size="18" />
          </button>
        </div>
      </div>

      <div v-if="onlineResults.length === 0 && !onlineSearching" class="online-empty">
        暂无匹配结果。请确认已在「书源」页导入并启用可用书源。
      </div>

      <div v-else class="online-grid">
        <article v-for="item in onlineResults" :key="`${item.origin}-${item.bookUrl}`" class="online-card">
          <div class="online-cover">
            <BookCover :name="item.name" :author="item.author" :cover-url="item.coverUrl" compact />
          </div>
          <div class="online-info">
            <div class="online-name">{{ item.name }}</div>
            <div class="online-meta">
              <span>{{ item.author || '未知作者' }}</span>
              <span class="dot">·</span>
              <span class="source-tag">{{ item.originName }}</span>
            </div>
            <p v-if="item.intro" class="online-intro">{{ item.intro }}</p>
            <div class="online-foot">
              <span v-if="item.latestChapterTitle" class="online-latest">{{ item.latestChapterTitle }}</span>
              <button
                class="btn btn-sm"
                :class="isInShelf(item.bookUrl) ? 'btn-outlined' : 'btn-primary'"
                :disabled="savingUrl === item.bookUrl"
                @click="addOrOpenOnlineBook(item)"
              >
                <BookOpen v-if="isInShelf(item.bookUrl)" :size="14" />
                <Plus v-else :size="14" />
                <span>{{ isInShelf(item.bookUrl) ? '立即阅读' : '加入书架' }}</span>
              </button>
            </div>
          </div>
        </article>
      </div>
    </section>

    <!-- Group filter chips & shelf summary -->
    <div v-if="reader.shelf.length > 0" class="filter-bar">
      <div class="chip-scroll">
        <button
          class="group-chip"
          :class="{ active: activeGroupId === -1 }"
          @click="activeGroupId = -1"
        >
          全部 ({{ reader.shelf.length }})
        </button>
        <button
          v-if="hasLocalBooks"
          class="group-chip"
          :class="{ active: activeGroupId === -2 }"
          @click="activeGroupId = -2"
        >
          本地书 ({{ localBookCount }})
        </button>
        <button
          v-for="g in visibleGroups"
          :key="g.groupId"
          class="group-chip"
          :class="{ active: activeGroupId === g.groupId }"
          @click="activeGroupId = g.groupId"
        >
          {{ g.groupName }}
        </button>
      </div>
      <div class="shelf-meta-note">
        <span v-if="localCache.activeSyncCount > 0" class="cache-active-note">
          <Loader2 :size="13" class="spin" />
          <span>同步到本机（{{ localCache.activeSyncCount }} 本）</span>
        </span>
        <span v-else-if="cacheActiveCount > 0" class="cache-active-note">
          <Loader2 :size="13" class="spin" />
          <span>服务端缓存中（{{ cacheActiveCount }} 本）</span>
        </span>
        <span v-else-if="app.syncStatus?.lastSyncMessage">{{ app.syncStatus.lastSyncMessage }}</span>
        <span v-else>共 {{ filteredBooks.length }} 本书</span>
      </div>
    </div>

    <!-- Loading skeleton -->
    <div v-if="loading && reader.shelf.length === 0" class="skeleton-grid">
      <div v-for="n in 8" :key="n" class="skeleton-card">
        <div class="skel-cover" />
        <div class="skel-line" />
        <div class="skel-line short" />
      </div>
    </div>

    <!-- Empty shelf state -->
    <section v-else-if="reader.shelf.length === 0" class="empty-shelf surface-card">
      <div class="empty-icon">
        <BookOpen :size="36" :stroke-width="1.5" />
      </div>
      <h2>书架还是空的</h2>
      <p>
        你可以在 Android 端 Legado / Legado-MD3 的 WebDAV 设置中连接本服务器自动同步书架与进度，
        或者直接上传备份 ZIP / 本地小说文件（TXT、EPUB、MOBI、AZW3、UMD、Markdown）。
      </p>
      <div class="empty-actions">
        <router-link to="/settings/sync" class="btn btn-primary" style="text-decoration: none">
          <Cloud :size="16" />
          <span>前往同步与传书</span>
        </router-link>
        <router-link to="/settings/sources" class="btn btn-outlined" style="text-decoration: none">
          <Code2 :size="16" />
          <span>导入书源</span>
        </router-link>
      </div>
    </section>

    <!-- Grid view -->
    <section v-else-if="app.shelfView === 'grid'" class="book-grid">
      <article
        v-for="book in filteredBooks"
        :key="book.bookUrl"
        class="book-card"
        @click="openBook(book)"
      >
        <div class="card-cover-wrap">
          <BookCover
            :name="book.name"
            :author="book.author"
            :cover-url="book.customCoverUrl || book.coverUrl"
            :unread-count="unreadChapters(book)"
            :progress-percent="bookProgressPercent(book)"
          />
          <div class="card-hover-tools" @click.stop>
            <button
              class="mini-tool"
              :class="{ caching: localCache.isSyncing(book.bookUrl) }"
              :title="localCache.isSyncing(book.bookUrl) ? '停止同步到浏览器本机' : '保留一份到浏览器本地（离线可读）'"
              :aria-label="localCache.isSyncing(book.bookUrl) ? '停止同步到浏览器本机' : '保留一份到浏览器本地'"
              @click="toggleBrowserLocalCache(book)"
            >
              <Square v-if="localCache.isSyncing(book.bookUrl)" :size="11" />
              <HardDrive v-else :size="13" />
            </button>
            <button
              v-if="!isLocalBook(book)"
              class="mini-tool"
              :class="{ caching: isBookCaching(book.bookUrl) }"
              :title="isBookCaching(book.bookUrl) ? '停止后台缓存' : '服务端缓存全书'"
              :aria-label="isBookCaching(book.bookUrl) ? '停止后台缓存' : '服务端缓存全书'"
              @click="toggleBookCache(book)"
            >
              <Square v-if="isBookCaching(book.bookUrl)" :size="12" />
              <Download v-else :size="14" />
            </button>
            <button
              class="mini-tool"
              title="刷新目录"
              aria-label="刷新目录"
              @click="refreshBookToc(book)"
            >
              <RefreshCw :size="14" :class="{ spin: refreshingUrl === book.bookUrl }" />
            </button>
            <button
              class="mini-tool danger"
              title="移出书架"
              aria-label="移出书架"
              @click="removeBook(book)"
            >
              <Trash2 :size="14" />
            </button>
          </div>
        </div>
        <div class="card-info">
          <h3 class="card-title" :title="book.name">{{ book.name }}</h3>
          <div class="card-author">{{ book.author || '佚名' }}</div>
          <div class="card-chapter" :title="book.durChapterTitle">
            {{ book.durChapterTitle || `第 ${(book.durChapterIndex || 0) + 1} 章` }}
          </div>
          <div v-if="cacheBadgeInfo(book) || localBrowserBadgeInfo(book)" class="card-badges-row">
            <div
              v-if="cacheBadgeInfo(book)"
              class="card-cache-badge"
              :class="cacheBadgeInfo(book)!.tone"
              :title="cacheBadgeInfo(book)!.tooltip"
            >
              <Loader2 v-if="cacheBadgeInfo(book)!.active" :size="11" class="spin" />
              <Check v-else-if="cacheBadgeInfo(book)!.done" :size="11" />
              <Download v-else :size="11" />
              <span>{{ cacheBadgeInfo(book)!.label }}</span>
            </div>
            <div
              v-if="localBrowserBadgeInfo(book)"
              class="card-cache-badge local-badge"
              :class="localBrowserBadgeInfo(book)!.tone"
              :title="localBrowserBadgeInfo(book)!.tooltip"
            >
              <Loader2 v-if="localBrowserBadgeInfo(book)!.active" :size="11" class="spin" />
              <HardDrive v-else :size="11" />
              <span>{{ localBrowserBadgeInfo(book)!.label }}</span>
            </div>
          </div>
        </div>
      </article>
    </section>

    <!-- List view -->
    <section v-else class="book-list">
      <article
        v-for="book in filteredBooks"
        :key="book.bookUrl"
        class="list-row surface-card"
        @click="openBook(book)"
      >
        <div class="list-cover">
          <BookCover
            :name="book.name"
            :author="book.author"
            :cover-url="book.customCoverUrl || book.coverUrl"
            compact
          />
        </div>
        <div class="list-body">
          <div class="list-top">
            <h3 class="list-title">{{ book.name }}</h3>
            <span
              v-if="cacheBadgeInfo(book)"
              class="list-cache-pill"
              :class="cacheBadgeInfo(book)!.tone"
              :title="cacheBadgeInfo(book)!.tooltip"
            >
              <Loader2 v-if="cacheBadgeInfo(book)!.active" :size="11" class="spin" />
              <Check v-else-if="cacheBadgeInfo(book)!.done" :size="11" />
              <span>{{ cacheBadgeInfo(book)!.label }}</span>
            </span>
            <span
              v-if="localBrowserBadgeInfo(book)"
              class="list-cache-pill local-badge"
              :class="localBrowserBadgeInfo(book)!.tone"
              :title="localBrowserBadgeInfo(book)!.tooltip"
            >
              <Loader2 v-if="localBrowserBadgeInfo(book)!.active" :size="11" class="spin" />
              <HardDrive v-else :size="11" />
              <span>{{ localBrowserBadgeInfo(book)!.label }}</span>
            </span>
            <span v-if="unreadChapters(book) > 0" class="list-unread">
              未读 {{ unreadChapters(book) }} 章
            </span>
          </div>
          <div class="list-meta">
            <span>{{ book.author || '佚名' }}</span>
            <span>·</span>
            <span>{{ isLocalBook(book) ? (book.origin?.startsWith('webDav::') ? '云端书库' : '本地书籍') : book.originName }}</span>
            <span>·</span>
            <span>{{ formatRelativeTime(book.durChapterTime) }}</span>
          </div>
          <div class="list-progress-line">
            <span class="list-ch">
              读至：{{ book.durChapterTitle || `第 ${(book.durChapterIndex || 0) + 1} 章` }}
            </span>
            <span class="list-pct">{{ bookProgressPercent(book) }}%</span>
          </div>
        </div>
        <div class="list-actions" @click.stop>
          <button
            class="icon-btn"
            :title="localCache.isSyncing(book.bookUrl) ? '停止同步到浏览器本机' : '保留一份到浏览器本地（离线可读）'"
            @click="toggleBrowserLocalCache(book)"
          >
            <Square v-if="localCache.isSyncing(book.bookUrl)" :size="15" />
            <HardDrive v-else :size="16" />
          </button>
          <button
            v-if="!isLocalBook(book)"
            class="icon-btn"
            :title="isBookCaching(book.bookUrl) ? '停止后台缓存' : '服务端缓存全书'"
            @click="toggleBookCache(book)"
          >
            <Square v-if="isBookCaching(book.bookUrl)" :size="15" />
            <Download v-else :size="16" />
          </button>
          <button
            class="icon-btn"
            title="刷新目录"
            @click="refreshBookToc(book)"
          >
            <RefreshCw :size="16" :class="{ spin: refreshingUrl === book.bookUrl }" />
          </button>
          <button
            class="icon-btn"
            title="移出书架"
            @click="removeBook(book)"
          >
            <Trash2 :size="16" />
          </button>
        </div>
      </article>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  BookOpen,
  Check,
  Cloud,
  Code2,
  Download,
  Globe,
  HardDrive,
  LayoutGrid,
  List,
  Loader2,
  Palette,
  Plus,
  RefreshCw,
  Search,
  Sparkles,
  Square,
  Trash2,
  X,
} from 'lucide-vue-next'
import BookCover from '@/components/BookCover.vue'
import { api } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useLocalCacheStore } from '@/stores/localCache'
import { useReaderStore } from '@/stores/reader'
import { useToastStore } from '@/stores/toast'
import type { Book, BookCacheTask, SearchBook } from '@/types'
import { MD3_SEED_PRESETS } from '@/utils/monetColor'

defineOptions({ name: 'BookshelfView' })

const router = useRouter()
const app = useAppStore()
const localCache = useLocalCacheStore()
const reader = useReaderStore()
const toast = useToastStore()

const searchInputRef = ref<HTMLInputElement>()
const searchQuery = ref('')
const activeGroupId = ref(-1)
const loading = ref(false)
const syncing = ref(false)
const refreshingUrl = ref<string | null>(null)
const showPaletteMenu = ref(false)

// Online WS search state
const onlineSearchOpen = ref(false)
const onlineKeyword = ref('')
const onlineSearching = ref(false)
const onlineResults = ref<SearchBook[]>([])
const savingUrl = ref<string | null>(null)
let searchWs: WebSocket | null = null

// Server-side online book cache progress
const cacheTasks = ref<Record<string, BookCacheTask>>({})
const cacheActiveCount = ref(0)
let cachePollTimer: number | null = null

const visibleGroups = computed(() =>
  reader.groups.filter(g => g.groupId > 0 && g.show),
)

function isLocalBook(book: Book): boolean {
  return (
    book.origin === 'loc_book' ||
    Boolean(book.origin?.startsWith('webDav::')) ||
    ((book.type || 0) & 256) !== 0
  )
}

const localBookCount = computed(
  () => reader.shelf.filter(b => isLocalBook(b)).length,
)
const hasLocalBooks = computed(() => localBookCount.value > 0)

const heroBook = computed<Book | null>(() => {
  if (reader.shelf.length === 0) return null
  return [...reader.shelf].sort((a, b) => (b.durChapterTime || 0) - (a.durChapterTime || 0))[0]
})

const filteredBooks = computed(() => {
  const q = searchQuery.value.trim().toLowerCase()
  return reader.shelf.filter(book => {
    if (activeGroupId.value === -2 && !isLocalBook(book)) return false
    if (activeGroupId.value > 0 && (book.group & activeGroupId.value) === 0 && book.group !== activeGroupId.value) {
      return false
    }
    if (!q) return true
    return (
      book.name.toLowerCase().includes(q) ||
      (book.author || '').toLowerCase().includes(q) ||
      (book.originName || '').toLowerCase().includes(q)
    )
  })
})

watch(
  () => heroBook.value?.customCoverUrl || heroBook.value?.coverUrl,
  cover => {
    app.applyCoverMonet(cover)
  },
  { immediate: true },
)

watch(
  () => app.shelfSort,
  sort => {
    fetchShelf(sort, true)
  },
)

async function fetchShelf(sort = app.shelfSort, force = false) {
  loading.value = reader.shelf.length === 0
  try {
    await reader.loadShelf(sort, force)
  } catch (e: any) {
    if (e?.response?.status !== 401) {
      toast.error('加载书架失败')
    }
  } finally {
    loading.value = false
  }
}

async function syncNow() {
  syncing.value = true
  try {
    const res = await api.pullProgress(true)
    if (res.isSuccess) {
      toast.show(res.data?.message || '同步完成')
      await fetchShelf(app.shelfSort, true)
      await app.loadSyncStatus()
    } else {
      toast.error(res.errorMsg || '同步失败')
    }
  } catch {
    toast.error('同步请求失败')
  } finally {
    syncing.value = false
  }
}

function openBook(book: Book) {
  reader.currentBook = book
  router.push({
    path: '/read',
    query: { url: book.bookUrl },
  })
}

async function refreshBookToc(book: Book) {
  refreshingUrl.value = book.bookUrl
  try {
    const res = await api.refreshToc(book.bookUrl)
    if (res.isSuccess) {
      toast.show(`《${book.name}》目录已更新（共 ${res.data?.length || 0} 章）`)
      await fetchShelf(app.shelfSort, true)
      loadCacheStatus()
    } else {
      toast.error(res.errorMsg || '更新目录失败')
    }
  } catch {
    toast.error('刷新目录失败')
  } finally {
    refreshingUrl.value = null
  }
}

function stopCachePoll() {
  if (cachePollTimer !== null) {
    window.clearTimeout(cachePollTimer)
    cachePollTimer = null
  }
}

async function loadCacheStatus() {
  stopCachePoll()
  try {
    const res = await api.getBookCacheStatus()
    if (res.isSuccess && res.data) {
      const next: Record<string, BookCacheTask> = {}
      for (const t of res.data.tasks) {
        next[t.bookUrl] = t
      }
      cacheTasks.value = next
      cacheActiveCount.value = res.data.summary.activeCount
      if (res.data.summary.activeCount > 0) {
        cachePollTimer = window.setTimeout(loadCacheStatus, 2500)
      }
    }
  } catch {
    // ignore transient errors
  }
}

function isBookCaching(bookUrl: string): boolean {
  const t = cacheTasks.value[bookUrl]
  return t?.status === 'running' || t?.status === 'queued'
}

function formatCacheSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

function cacheBadgeInfo(book: Book): {
  label: string
  tone: 'active' | 'done' | 'partial'
  active: boolean
  done: boolean
  tooltip: string
} | null {
  if (isLocalBook(book)) return null
  const task = cacheTasks.value[book.bookUrl]
  if (!task) return null
  const total = Math.max(task.totalCount || 0, book.totalChapterNum || 0)
  const cached = task.cachedCount || 0
  if (task.status === 'running' || task.status === 'queued') {
    const label = total > 0 ? `缓存中 ${cached}/${total}` : '正在解析目录…'
    return {
      label,
      tone: 'active',
      active: true,
      done: false,
      tooltip: `服务器后台缓存中（已占用 ${formatCacheSize(task.cacheBytes)}）`,
    }
  }
  if (total > 0 && cached >= total) {
    return {
      label: `已缓存 ${cached} 章`,
      tone: 'done',
      active: false,
      done: true,
      tooltip: `全书已在服务器缓存（${formatCacheSize(task.cacheBytes)}），阅读直接命中缓存`,
    }
  }
  if (cached > 0) {
    return {
      label: total > 0 ? `已缓存 ${cached}/${total}` : `已缓存 ${cached} 章`,
      tone: 'partial',
      active: false,
      done: false,
      tooltip: `服务器已缓存 ${cached} 章（${formatCacheSize(task.cacheBytes)}），可点击下载按钮补全剩余章节`,
    }
  }
  return null
}

async function toggleBookCache(book: Book) {
  if (isBookCaching(book.bookUrl)) {
    try {
      const res = await api.cancelBookCache(book.bookUrl)
      if (res.isSuccess) {
        toast.show(`已暂停缓存《${book.name}》`)
        await loadCacheStatus()
      }
    } catch {
      toast.error('暂停缓存失败')
    }
    return
  }
  try {
    const res = await api.startBookCache(book.bookUrl)
    if (res.isSuccess) {
      toast.show(`已开始服务端后台缓存《${book.name}》`)
      await loadCacheStatus()
    } else {
      toast.error(res.errorMsg || '启动缓存失败')
    }
  } catch {
    toast.error('启动缓存失败')
  }
}

function localBrowserBadgeInfo(book: Book): {
  label: string
  tone: 'active' | 'done' | 'partial'
  active: boolean
  tooltip: string
} | null {
  const active = localCache.activeSyncs[book.bookUrl]
  if (active) {
    return {
      label: active.total > 0 ? `存本机 ${active.synced}/${active.total}` : '存本机中…',
      tone: 'active',
      active: true,
      tooltip: '正在将服务端章节同步到浏览器本地 IndexedDB',
    }
  }
  const meta = localCache.getBookMeta(book.bookUrl)
  if (!meta || meta.cachedCount <= 0) return null
  const total = Math.max(meta.totalChapters || 0, book.totalChapterNum || 0)
  const done = total > 0 && meta.cachedCount >= total
  return {
    label: done ? `本机 ${meta.cachedCount} 章` : `本机 ${meta.cachedCount}/${total || meta.cachedCount}`,
    tone: done ? 'done' : 'partial',
    active: false,
    tooltip: `已在当前浏览器离线保存 ${meta.cachedCount} 章（约 ${formatCacheSize(meta.totalBytes)}），断网可直接阅读`,
  }
}

async function toggleBrowserLocalCache(book: Book) {
  if (localCache.isSyncing(book.bookUrl)) {
    localCache.cancelSync(book.bookUrl)
    toast.show(`已暂停《${book.name}》同步到浏览器本地`)
    return
  }
  try {
    const res = await localCache.syncBookToBrowser(book)
    if (res.cancelled) {
      toast.show(`已暂停《${book.name}》同步到浏览器本地`)
    } else if (res.cachedCount === 0) {
      toast.show(`服务端暂未缓存《${book.name}》，请先点击下载按钮在服务端缓存`)
    } else if (res.addedCount > 0) {
      toast.show(`《${book.name}》已保留到浏览器本地（共 ${res.cachedCount} 章，新增 ${res.addedCount} 章）`)
    } else {
      toast.show(`《${book.name}》浏览器本地缓存已是最新（共 ${res.cachedCount} 章）`)
    }
  } catch {
    toast.error(`同步《${book.name}》到浏览器本地失败`)
  }
}

async function removeBook(book: Book) {
  if (!window.confirm(`确定将《${book.name}》移出书架吗？`)) return
  try {
    const res = await api.deleteBook(book)
    if (res.isSuccess) {
      void localCache.clearBook(book.bookUrl)
      toast.show(`已移出《${book.name}》`)
      await fetchShelf(app.shelfSort, true)
      loadCacheStatus()
    } else {
      toast.error(res.errorMsg || '删除失败')
    }
  } catch {
    toast.error('删除书籍失败')
  }
}

function startOnlineSearch() {
  const kw = searchQuery.value.trim()
  if (!kw) return
  stopOnlineSearch()
  onlineKeyword.value = kw
  onlineResults.value = []
  onlineSearchOpen.value = true
  onlineSearching.value = true

  searchWs = api.searchBooksWs(
    kw,
    batch => {
      const seen = new Set(onlineResults.value.map(b => `${b.origin}|${b.bookUrl}`))
      for (const b of batch) {
        const key = `${b.origin}|${b.bookUrl}`
        if (!seen.has(key)) {
          seen.add(key)
          onlineResults.value.push(b)
        }
      }
    },
    () => {
      onlineSearching.value = false
    },
    () => {
      onlineSearching.value = false
      toast.error('全网搜索连接中断')
    },
  )
}

function stopOnlineSearch() {
  if (searchWs) {
    searchWs.close()
    searchWs = null
  }
  onlineSearching.value = false
}

function closeOnlineSearch() {
  stopOnlineSearch()
  onlineSearchOpen.value = false
}

function clearSearch() {
  searchQuery.value = ''
  searchInputRef.value?.blur()
}

function isInShelf(bookUrl: string) {
  return reader.shelf.some(b => b.bookUrl === bookUrl)
}

async function addOrOpenOnlineBook(item: SearchBook) {
  const existing = reader.shelf.find(b => b.bookUrl === item.bookUrl)
  if (existing) {
    openBook(existing)
    return
  }
  savingUrl.value = item.bookUrl
  try {
    const res = await api.saveBook(item)
    if (res.isSuccess) {
      toast.show(`已将《${item.name}》加入书架，正在后台缓存章节`)
      await fetchShelf(app.shelfSort, true)
      loadCacheStatus()
    } else {
      toast.error(res.errorMsg || '加入书架失败')
    }
  } catch {
    toast.error('加入书架失败')
  } finally {
    savingUrl.value = null
  }
}

function unreadChapters(book: Book): number {
  const total = book.totalChapterNum || 0
  if (total <= 0) return 0
  return Math.max(0, total - (book.durChapterIndex || 0) - 1)
}

function bookProgressPercent(book: Book): number {
  const total = Math.max(1, book.totalChapterNum || 0)
  const idx = Math.min(total, (book.durChapterIndex || 0) + 1)
  return Math.round((idx / total) * 100)
}

function formatRelativeTime(ts?: number): string {
  if (!ts) return '未开始阅读'
  const diff = Date.now() - ts
  if (diff < 60_000) return '刚刚'
  if (diff < 3_600_000) return `${Math.floor(diff / 60_000)} 分钟前`
  if (diff < 86_400_000) return `${Math.floor(diff / 3_600_000)} 小时前`
  if (diff < 30 * 86_400_000) return `${Math.floor(diff / 86_400_000)} 天前`
  return new Date(ts).toLocaleDateString()
}

function onGlobalKeydown(e: KeyboardEvent) {
  if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    searchInputRef.value?.focus()
    searchInputRef.value?.select()
  } else if (
    e.key === '/' &&
    document.activeElement?.tagName !== 'INPUT' &&
    document.activeElement?.tagName !== 'TEXTAREA'
  ) {
    e.preventDefault()
    searchInputRef.value?.focus()
  }
}

function onDocClick(e: MouseEvent) {
  const target = e.target as HTMLElement | null
  if (showPaletteMenu.value && !target?.closest('.palette-wrap')) {
    showPaletteMenu.value = false
  }
}

onMounted(() => {
  fetchShelf(app.shelfSort, false)
  app.loadSyncStatus()
  loadCacheStatus()
  void localCache.init()
  window.addEventListener('keydown', onGlobalKeydown)
  document.addEventListener('click', onDocClick)
})

onActivated(() => {
  fetchShelf(app.shelfSort, false)
  loadCacheStatus()
  void localCache.refreshMetas()
})

onDeactivated(() => {
  stopCachePoll()
})

onBeforeUnmount(() => {
  stopOnlineSearch()
  stopCachePoll()
  window.removeEventListener('keydown', onGlobalKeydown)
  document.removeEventListener('click', onDocClick)
})
</script>

<style scoped>
.shelf-page {
  max-width: 1320px;
  margin: 0 auto;
  padding: 20px 28px 48px;
}

.shelf-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
  margin-bottom: 22px;
}

.search-wrap {
  position: relative;
  flex: 1;
  min-width: 240px;
  max-width: 520px;
  display: flex;
  align-items: center;
}

.search-ico {
  position: absolute;
  left: 15px;
  color: var(--md-on-surface-variant);
  pointer-events: none;
}

.search-field {
  width: 100%;
  height: 44px;
  padding: 0 86px 0 42px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-elevated);
  font-size: 14px;
  transition: border-color 160ms var(--ease-standard), box-shadow 160ms var(--ease-standard);
}

.search-field:focus {
  border-color: var(--md-primary);
  box-shadow: 0 0 0 3px var(--md-primary-container);
  outline: none;
}

.search-action {
  position: absolute;
  right: 6px;
  height: 32px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: none;
  background: var(--md-primary);
  color: var(--md-on-primary);
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12.5px;
  font-weight: 500;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.palette-wrap {
  position: relative;
}

.palette-popover {
  position: absolute;
  right: 0;
  top: 46px;
  width: 260px;
  padding: 14px 16px;
  z-index: 60;
  box-shadow: 0 14px 36px rgba(0, 0, 0, 0.14);
}

.pop-title {
  font-size: 13px;
  font-weight: 600;
  margin-bottom: 10px;
}

.seed-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.seed-dot {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: 2px solid transparent;
  transition: transform 140ms;
}

.seed-dot.active {
  border-color: var(--md-on-surface);
  transform: scale(1.1);
}

.monet-toggle {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
  cursor: pointer;
}

.sort-select {
  height: 38px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-elevated);
  font-size: 13px;
}

.view-toggle {
  display: inline-flex;
  background: var(--md-surface-container-low);
  padding: 3px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
}

.view-toggle button {
  width: 34px;
  height: 32px;
  border-radius: var(--radius-pill);
  border: none;
  background: transparent;
  color: var(--md-on-surface-variant);
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.view-toggle button.active {
  background: var(--md-surface-elevated);
  color: var(--md-primary);
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.08);
}

/* Online Search Drawer */
.online-panel {
  padding: 18px 20px;
  margin-bottom: 24px;
}

.online-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.online-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 15px;
  font-weight: 600;
}

.online-count,
.online-status {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
}

.online-controls {
  display: flex;
  align-items: center;
  gap: 6px;
}

.online-empty {
  padding: 24px 0;
  text-align: center;
  font-size: 14px;
  color: var(--md-on-surface-variant);
}

.online-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 14px;
  max-height: 460px;
  overflow-y: auto;
}

.online-card {
  display: flex;
  gap: 12px;
  padding: 12px;
  border-radius: var(--radius-md);
  background: var(--md-surface-container-low);
}

.online-cover {
  width: 64px;
  flex-shrink: 0;
}

.online-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.online-name {
  font-size: 14.5px;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.online-meta {
  font-size: 12px;
  color: var(--md-on-surface-variant);
  display: flex;
  align-items: center;
  gap: 5px;
}

.source-tag {
  padding: 1px 6px;
  border-radius: 6px;
  background: var(--md-secondary-container);
  color: var(--md-on-secondary-container);
}

.online-intro {
  margin: 2px 0 0;
  font-size: 12px;
  line-height: 1.5;
  color: var(--md-on-surface-variant);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.online-foot {
  margin-top: auto;
  padding-top: 6px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.online-latest {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.btn-sm {
  min-height: 30px;
  padding: 0 11px;
  font-size: 12.5px;
  flex-shrink: 0;
}

/* Continue Reading Hero Card */
.hero-card {
  display: flex;
  align-items: center;
  gap: 24px;
  padding: 22px 26px;
  border-radius: 22px;
  margin-bottom: 24px;
  cursor: pointer;
  background: linear-gradient(
    135deg,
    var(--md-primary-container) 0%,
    var(--md-surface-container-low) 62%,
    var(--md-surface-elevated) 100%
  );
  border: 1px solid var(--md-outline-variant);
  transition: transform 200ms var(--ease-standard), box-shadow 200ms var(--ease-standard);
}

.hero-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 12px 30px rgba(0, 0, 0, 0.06);
}

.hero-cover {
  width: 112px;
  flex-shrink: 0;
}

.hero-body {
  flex: 1;
  min-width: 0;
}

.hero-kicker {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--md-on-primary-container);
  margin-bottom: 6px;
}

.local-pill {
  padding: 1px 8px;
  border-radius: 999px;
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
  font-size: 11px;
}

.hero-title {
  margin: 0 0 4px;
  font-family: 'LXGW WenKai Screen', 'Source Han Serif SC', serif;
  font-size: clamp(20px, 2.2vw, 26px);
  font-weight: 600;
  line-height: 1.25;
}

.hero-author {
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
  margin-bottom: 8px;
}

.hero-chapter {
  font-size: 14px;
  color: var(--md-on-surface);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-bottom: 10px;
}

.hero-progress-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.hero-bar {
  flex: 1;
  max-width: 280px;
  height: 6px;
  border-radius: 999px;
  background: rgba(0, 0, 0, 0.1);
  overflow: hidden;
}

.hero-bar-fill {
  height: 100%;
  border-radius: 999px;
  background: var(--md-primary);
}

.hero-pct {
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
  font-variant-numeric: tabular-nums;
}

.hero-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

/* Filter chips */
.filter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}

.chip-scroll {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.group-chip {
  height: 33px;
  padding: 0 14px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-elevated);
  color: var(--md-on-surface-variant);
  font-size: 13px;
  font-weight: 500;
  transition: background-color 150ms, border-color 150ms, color 150ms;
}

.group-chip.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  border-color: var(--md-primary);
}

.shelf-meta-note {
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
}

/* Book Grid */
.book-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(156px, 1fr));
  gap: 24px 20px;
}

.book-card {
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 9px;
}

.card-cover-wrap {
  position: relative;
  transition: transform 200ms var(--ease-standard);
}

.book-card:hover .card-cover-wrap {
  transform: translateY(-4px);
}

.card-hover-tools {
  position: absolute;
  left: 7px;
  top: 7px;
  display: flex;
  gap: 5px;
  opacity: 0;
  transition: opacity 160ms var(--ease-standard);
}

.book-card:hover .card-hover-tools,
.book-card:focus-within .card-hover-tools {
  opacity: 1;
}

.mini-tool {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: none;
  background: rgba(20, 24, 22, 0.72);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  backdrop-filter: blur(4px);
}

.mini-tool.danger:hover {
  background: var(--md-danger);
}

.mini-tool.caching {
  background: var(--md-primary);
  color: var(--md-on-primary);
}

.cache-active-note {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--md-primary);
  font-weight: 500;
}

.card-badges-row {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 3px;
}

.card-cache-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  align-self: flex-start;
  padding: 2px 7px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  background: var(--md-surface-container);
  color: var(--md-on-surface-variant);
}

.card-cache-badge.local-badge.done,
.list-cache-pill.local-badge.done {
  background: color-mix(in srgb, var(--md-tertiary, #2f7d5b) 15%, transparent);
  color: var(--md-tertiary, #2f7d5b);
}

.card-cache-badge.active,
.list-cache-pill.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.card-cache-badge.done,
.list-cache-pill.done {
  background: color-mix(in srgb, var(--md-primary) 13%, transparent);
  color: var(--md-primary);
}

.list-cache-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11.5px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--md-surface-container);
  color: var(--md-on-surface-variant);
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}

.card-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.card-title {
  margin: 0;
  font-size: 14.5px;
  font-weight: 600;
  line-height: 1.35;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.card-author {
  font-size: 12px;
  color: var(--md-on-surface-variant);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.card-chapter {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
  opacity: 0.82;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* Book List */
.book-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.list-row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 12px 16px;
  cursor: pointer;
  transition: border-color 160ms, background-color 160ms;
}

.list-row:hover {
  border-color: var(--md-primary);
}

.list-cover {
  width: 52px;
  flex-shrink: 0;
}

.list-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.list-top {
  display: flex;
  align-items: center;
  gap: 10px;
}

.list-title {
  margin: 0;
  font-size: 15.5px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.list-unread {
  font-size: 11.5px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  flex-shrink: 0;
}

.list-meta {
  display: flex;
  gap: 6px;
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
}

.list-progress-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
}

.list-ch {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.list-pct {
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: var(--md-primary);
}

.list-actions {
  display: flex;
  gap: 2px;
}

/* Empty & Skeleton */
.empty-shelf {
  max-width: 540px;
  margin: 48px auto;
  padding: 40px 30px;
  text-align: center;
}

.empty-icon {
  width: 68px;
  height: 68px;
  margin: 0 auto 14px;
  border-radius: 22px;
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  display: flex;
  align-items: center;
  justify-content: center;
}

.empty-shelf h2 {
  margin: 0 0 8px;
  font-size: 20px;
}

.empty-shelf p {
  margin: 0 0 22px;
  font-size: 14px;
  line-height: 1.7;
  color: var(--md-on-surface-variant);
}

.empty-actions {
  display: flex;
  justify-content: center;
  gap: 12px;
  flex-wrap: wrap;
}

.skeleton-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(156px, 1fr));
  gap: 24px 20px;
}

.skel-cover {
  aspect-ratio: 2 / 3;
  border-radius: 10px;
  background: var(--md-surface-container);
  animation: pulse 1.3s ease-in-out infinite;
}

.skel-line {
  height: 13px;
  margin-top: 10px;
  border-radius: 6px;
  background: var(--md-surface-container);
  animation: pulse 1.3s ease-in-out infinite;
}

.skel-line.short {
  width: 60%;
  margin-top: 6px;
}

@keyframes pulse {
  50% {
    opacity: 0.45;
  }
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
  .shelf-page {
    padding: 14px 16px 32px;
  }
  .hide-sm {
    display: none;
  }
  .hero-card {
    padding: 16px;
    gap: 14px;
  }
  .hero-cover {
    width: 82px;
  }
  .book-grid {
    grid-template-columns: repeat(auto-fill, minmax(112px, 1fr));
    gap: 18px 13px;
  }
  .card-hover-tools {
    opacity: 1;
  }
}
</style>
