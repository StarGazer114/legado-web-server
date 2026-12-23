<template>
  <section class="show-panel">
    <!-- Compact Toolbar: Shelf filter, Page jump, Layout toggle, Refresh -->
    <div class="show-toolbar">
      <div class="toolbar-left">
        <div class="filter-pills" role="group" aria-label="书架状态筛选">
          <button
            v-for="opt in FILTER_OPTIONS"
            :key="opt.id"
            class="filter-pill"
            :class="{ active: filterMode === opt.id }"
            @click="filterMode = opt.id"
          >
            {{ opt.label }}
          </button>
        </div>
      </div>

      <div class="toolbar-right">
        <button
          v-if="!searchKeyword"
          class="tool-chip"
          title="跳转到指定页码"
          @click="openJumpDialog"
        >
          <span>第 {{ currentPage }} 页</span>
        </button>

        <button
          class="icon-btn tool-icon"
          :title="layoutMode === 'grid' ? '切换为列表模式' : '切换为封面网格'"
          @click="$emit('toggle-layout')"
        >
          <List v-if="layoutMode === 'grid'" :size="18" />
          <LayoutGrid v-else :size="18" />
        </button>

        <button
          class="icon-btn tool-icon"
          title="刷新当前列表"
          :disabled="loading && books.length === 0"
          @click="reload(1)"
        >
          <RefreshCw :size="17" :class="{ spin: loading && books.length === 0 }" />
        </button>
      </div>
    </div>

    <!-- Jump Page inline bar -->
    <div v-if="jumpOpen" class="jump-bar">
      <span class="jump-label">跳转到页码</span>
      <input
        v-model.number="jumpInput"
        class="jump-input"
        type="number"
        min="1"
        max="999"
        @keydown.enter="confirmJump"
      />
      <button class="btn btn-primary btn-sm" @click="confirmJump">前往</button>
      <button class="btn btn-outlined btn-sm" @click="jumpOpen = false">取消</button>
    </div>

    <!-- Initial loading skeleton -->
    <div v-if="loading && books.length === 0" class="loading-box">
      <Loader2 :size="24" class="spin" />
      <span>正在从书源获取书籍列表…</span>
    </div>

    <!-- Error state when empty -->
    <div v-else-if="errorMsg && books.length === 0" class="state-card">
      <AlertCircle :size="26" class="state-ico error" />
      <div class="state-title">加载失败</div>
      <p class="state-desc">{{ errorMsg }}</p>
      <button class="btn btn-tonal btn-sm" @click="reload(currentPage)">重试</button>
    </div>

    <!-- Empty state -->
    <div v-else-if="!loading && visibleBooks.length === 0" class="state-card">
      <BookOpen :size="26" class="state-ico" />
      <div class="state-title">{{ books.length > 0 ? '当前筛选条件下无书籍' : '该分类暂无书籍' }}</div>
      <p class="state-desc">
        {{
          books.length > 0
            ? '你可以切换上方筛选条件，或继续加载下一页。'
            : '书源可能已改版、需要登录，或此分类暂无内容。'
        }}
      </p>
      <div class="state-actions">
        <button v-if="books.length > 0 && hasMore" class="btn btn-tonal btn-sm" @click="loadNextPage">
          加载下一页
        </button>
        <button v-if="filterMode !== 0" class="btn btn-outlined btn-sm" @click="filterMode = 0">
          显示全部
        </button>
      </div>
    </div>

    <!-- Books List Mode (mirrors SearchBookListItem.kt) -->
    <div v-else-if="layoutMode === 'list'" class="book-list">
      <article
        v-for="item in visibleBooks"
        :key="`${item.origin}-${item.bookUrl}`"
        class="book-row"
        role="button"
        tabindex="0"
        @click="$emit('select-book', item)"
        @keydown.enter="$emit('select-book', item)"
      >
        <div class="row-cover-wrap">
          <BookCover
            :name="item.name"
            :author="item.author"
            :cover-url="item.coverUrl || undefined"
            :source-origin="item.origin"
            compact
          />
          <span
            v-if="liveShelfState(item) === 'IN_SHELF'"
            class="shelf-corner in-shelf"
            title="已在书架"
          >
            <Check :size="11" :stroke-width="2.6" />
          </span>
          <span
            v-else-if="liveShelfState(item) === 'SAME_NAME_AUTHOR'"
            class="shelf-corner same-name"
            title="书架已有同名同作者书籍"
          >
            <Shuffle :size="11" :stroke-width="2.4" />
          </span>
        </div>

        <div class="row-body">
          <div class="row-title-line">
            <h3 class="row-title">{{ item.name }}</h3>
            <span v-if="liveShelfState(item) === 'IN_SHELF'" class="row-badge in-shelf">在架</span>
          </div>

          <div class="row-meta">
            <span class="row-author">{{ item.author || '佚名' }}</span>
            <span v-if="item.wordCount" class="meta-dot">·</span>
            <span v-if="item.wordCount">{{ item.wordCount }}</span>
          </div>

          <div v-if="splitKinds(item.kind).length > 0" class="row-tags">
            <span v-for="(k, idx) in splitKinds(item.kind)" :key="idx" class="row-tag">{{ k }}</span>
          </div>

          <p v-if="item.intro" class="row-intro">{{ cleanIntro(item.intro) }}</p>

          <div v-if="item.latestChapterTitle" class="row-latest">
            最新：{{ item.latestChapterTitle }}
          </div>
        </div>
      </article>
    </div>

    <!-- Books Grid Mode (mirrors SearchBookGridItem.kt) -->
    <div
      v-else
      class="book-grid"
      :style="{ '--explore-grid-cols': gridCount }"
    >
      <article
        v-for="item in visibleBooks"
        :key="`${item.origin}-${item.bookUrl}`"
        class="grid-card"
        role="button"
        tabindex="0"
        @click="$emit('select-book', item)"
        @keydown.enter="$emit('select-book', item)"
      >
        <div class="grid-cover-wrap">
          <BookCover
            :name="item.name"
            :author="item.author"
            :cover-url="item.coverUrl || undefined"
            :source-origin="item.origin"
            compact
          />
          <span
            v-if="liveShelfState(item) === 'IN_SHELF'"
            class="shelf-corner in-shelf"
            title="已在书架"
          >
            <Check :size="11" :stroke-width="2.6" />
          </span>
          <span
            v-else-if="liveShelfState(item) === 'SAME_NAME_AUTHOR'"
            class="shelf-corner same-name"
            title="书架已有同名同作者书籍"
          >
            <Shuffle :size="11" :stroke-width="2.4" />
          </span>
        </div>
        <div class="grid-name">{{ item.name }}</div>
        <div class="grid-author">{{ item.author || '佚名' }}</div>
      </article>
    </div>

    <!-- Load More Footer + Infinite Scroll Sentinel -->
    <div v-if="books.length > 0" ref="sentinelRef" class="load-footer">
      <div v-if="loading" class="footer-loading">
        <Loader2 :size="16" class="spin" />
        <span>正在加载第 {{ currentPage + 1 }} 页…</span>
      </div>
      <div v-else-if="errorMsg" class="footer-error">
        <span>{{ errorMsg }}</span>
        <button class="btn btn-outlined btn-sm" @click="loadNextPage">重试</button>
      </div>
      <button v-else-if="hasMore" class="btn btn-tonal btn-sm" @click="loadNextPage">
        加载更多（第 {{ currentPage + 1 }} 页）
      </button>
      <span v-else class="footer-end">已到底部 · 共 {{ books.length }} 本</span>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  AlertCircle,
  BookOpen,
  Check,
  LayoutGrid,
  List,
  Loader2,
  RefreshCw,
  Shuffle,
} from 'lucide-vue-next'
import BookCover from '@/components/BookCover.vue'
import { api } from '@/api/client'
import { useReaderStore } from '@/stores/reader'
import type { BookShelfState, ExploreBookItem } from '@/types'

const props = defineProps<{
  sourceUrl: string
  exploreUrl?: string | null
  searchKeyword?: string | null
  layoutMode: 'list' | 'grid'
  gridCount: number
}>()

defineEmits<{
  (e: 'select-book', book: ExploreBookItem): void
  (e: 'toggle-layout'): void
}>()

const FILTER_OPTIONS = [
  { id: 0, label: '全部' },
  { id: 1, label: '未入架' },
  { id: 2, label: '隐藏在架' },
]

// Lightweight in-memory page cache so switching category tabs is instant
interface PageCacheEntry {
  books: ExploreBookItem[]
  page: number
  hasMore: boolean
}
const pageCache = new Map<string, PageCacheEntry>()

const reader = useReaderStore()
const books = ref<ExploreBookItem[]>([])
const currentPage = ref(1)
const hasMore = ref(true)
const loading = ref(false)
const errorMsg = ref<string | null>(null)
const filterMode = ref(0)
const jumpOpen = ref(false)
const jumpInput = ref(1)
const sentinelRef = ref<HTMLElement>()

let observer: IntersectionObserver | null = null
let activeSeq = 0

const cacheKey = computed(() =>
  props.searchKeyword
    ? `search::${props.sourceUrl}::${props.searchKeyword}`
    : `explore::${props.sourceUrl}::${props.exploreUrl || ''}`,
)

function liveShelfState(item: ExploreBookItem): BookShelfState {
  if (reader.shelf.some(b => b.bookUrl === item.bookUrl)) return 'IN_SHELF'
  if (
    reader.shelf.some(
      b =>
        b.name.trim() === item.name.trim() &&
        b.author.trim() === item.author.trim(),
    )
  ) {
    return 'SAME_NAME_AUTHOR'
  }
  return item.shelfState || 'NOT_IN_SHELF'
}

const visibleBooks = computed(() => {
  if (filterMode.value === 1) {
    return books.value.filter(b => liveShelfState(b) === 'NOT_IN_SHELF')
  }
  if (filterMode.value === 2) {
    return books.value.filter(b => liveShelfState(b) !== 'IN_SHELF')
  }
  return books.value
})

function splitKinds(kind?: string | null): string[] {
  if (!kind) return []
  return kind
    .split(/[,，/\s]+/)
    .map(s => s.trim())
    .filter(Boolean)
    .slice(0, 3)
}

function cleanIntro(intro?: string | null): string {
  return (intro || '').replace(/<[^>]+>/g, '').replace(/\s+/g, ' ').trim()
}

async function fetchPage(page: number, append: boolean) {
  if (!props.sourceUrl) return
  if (!props.searchKeyword && !props.exploreUrl) return
  const seq = ++activeSeq
  loading.value = true
  errorMsg.value = null
  if (!append) {
    books.value = []
    hasMore.value = true
  }

  try {
    const res = props.searchKeyword
      ? await api.searchInExploreSource(props.sourceUrl, props.searchKeyword, page)
      : await api.getExploreBooks(props.sourceUrl, props.exploreUrl!, page)
    if (seq !== activeSeq) return
    if (!res.isSuccess) {
      errorMsg.value = res.errorMsg || '书源返回异常'
      if (append) hasMore.value = false
      return
    }
    const incoming = res.data?.books || []
    if (append) {
      const existingUrls = new Set(books.value.map(b => b.bookUrl))
      const fresh = incoming.filter(b => !existingUrls.has(b.bookUrl))
      if (fresh.length === 0) {
        hasMore.value = false
      } else {
        books.value = [...books.value, ...fresh]
        currentPage.value = page
        hasMore.value = Boolean(res.data?.hasMore)
      }
    } else {
      books.value = incoming
      currentPage.value = page
      hasMore.value = Boolean(res.data?.hasMore) && incoming.length > 0
    }
    pageCache.set(cacheKey.value, {
      books: books.value,
      page: currentPage.value,
      hasMore: hasMore.value,
    })
  } catch (err: any) {
    if (seq !== activeSeq) return
    errorMsg.value = err?.message || '网络请求失败'
  } finally {
    if (seq === activeSeq) loading.value = false
  }
}

function reload(page = 1) {
  pageCache.delete(cacheKey.value)
  fetchPage(page, false)
}

function loadNextPage() {
  if (loading.value || !hasMore.value) return
  fetchPage(currentPage.value + 1, true)
}

function openJumpDialog() {
  jumpInput.value = currentPage.value
  jumpOpen.value = !jumpOpen.value
}

function confirmJump() {
  const target = Math.max(1, Math.min(999, Math.round(Number(jumpInput.value) || 1)))
  jumpOpen.value = false
  reload(target)
}

watch(
  cacheKey,
  key => {
    jumpOpen.value = false
    errorMsg.value = null
    const cached = pageCache.get(key)
    if (cached && cached.books.length > 0) {
      activeSeq++
      loading.value = false
      books.value = cached.books
      currentPage.value = cached.page
      hasMore.value = cached.hasMore
      return
    }
    fetchPage(1, false)
  },
  { immediate: true },
)

onMounted(() => {
  observer = new IntersectionObserver(
    entries => {
      if (entries[0]?.isIntersecting && !loading.value && hasMore.value && !errorMsg.value && books.value.length > 0) {
        loadNextPage()
      }
    },
    { rootMargin: '220px' },
  )
})

watch(sentinelRef, (el, prev) => {
  if (prev) observer?.unobserve(prev)
  if (el) observer?.observe(el)
})

onBeforeUnmount(() => {
  observer?.disconnect()
})
</script>

<style scoped>
.show-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.show-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.toolbar-left,
.toolbar-right {
  display: flex;
  align-items: center;
  gap: 6px;
}

.filter-pills {
  display: inline-flex;
  gap: 4px;
  padding: 3px;
  border-radius: 999px;
  background: var(--md-surface-container-low);
}

.filter-pill {
  border: none;
  background: transparent;
  color: var(--md-on-surface-variant);
  font-size: 12px;
  font-weight: 500;
  padding: 5px 11px;
  border-radius: 999px;
  cursor: pointer;
  transition: background-color 140ms, color 140ms;
}

.filter-pill.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  font-weight: 600;
}

.tool-chip {
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  color: var(--md-on-surface-variant);
  font-size: 12px;
  font-weight: 500;
  padding: 5px 10px;
  border-radius: 999px;
  cursor: pointer;
}

.tool-chip:hover {
  background: var(--md-surface-container);
  color: var(--md-on-surface);
}

.tool-icon {
  width: 34px;
  height: 34px;
}

.jump-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-radius: 14px;
  background: var(--md-surface-container-low);
  border: 1px solid var(--md-outline-variant);
}

.jump-label {
  font-size: 13px;
  color: var(--md-on-surface-variant);
}

.jump-input {
  width: 72px;
  padding: 5px 10px;
  border-radius: 10px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface);
  color: var(--md-on-surface);
  font-size: 13.5px;
}

.loading-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 64px 20px;
  color: var(--md-on-surface-variant);
  font-size: 13.5px;
}

.state-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 8px;
  padding: 52px 20px;
  border-radius: 20px;
  background: var(--md-surface-container-low);
}

.state-ico {
  color: var(--md-on-surface-variant);
}

.state-ico.error {
  color: var(--md-error, #ba1a1a);
}

.state-title {
  font-size: 15px;
  font-weight: 600;
}

.state-desc {
  margin: 0;
  font-size: 13px;
  color: var(--md-on-surface-variant);
  max-width: 340px;
  line-height: 1.5;
}

.state-actions {
  display: flex;
  gap: 8px;
  margin-top: 4px;
}

/* List layout */
.book-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 10px;
}

.book-row {
  display: flex;
  gap: 13px;
  padding: 12px;
  border-radius: 18px;
  background: var(--md-surface-container-low);
  border: 1px solid color-mix(in srgb, var(--md-outline-variant) 65%, transparent);
  cursor: pointer;
  transition: transform 150ms var(--ease-standard), background-color 150ms;
}

.book-row:hover {
  background: var(--md-surface-container);
  transform: translateY(-1px);
}

.row-cover-wrap {
  position: relative;
  width: 72px;
  flex-shrink: 0;
}

.shelf-corner {
  position: absolute;
  top: 4px;
  right: 4px;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 2px 6px rgba(0, 0, 0, 0.25);
}

.shelf-corner.in-shelf {
  background: var(--md-primary);
  color: var(--md-on-primary);
}

.shelf-corner.same-name {
  background: var(--md-surface-elevated);
  color: var(--md-primary);
}

.row-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.row-title-line {
  display: flex;
  align-items: center;
  gap: 6px;
}

.row-title {
  margin: 0;
  font-size: 15px;
  font-weight: 650;
  line-height: 1.3;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.row-badge {
  flex-shrink: 0;
  font-size: 10.5px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 999px;
}

.row-badge.in-shelf {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.row-meta {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
}

.row-author {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.meta-dot {
  opacity: 0.5;
}

.row-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.row-tag {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 7px;
  background: var(--md-surface-container-high);
  color: var(--md-on-surface-variant);
}

.row-intro {
  margin: 2px 0 0;
  font-size: 12.5px;
  line-height: 1.48;
  color: var(--md-on-surface-variant);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.row-latest {
  margin-top: auto;
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
  opacity: 0.85;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* Grid layout */
.book-grid {
  display: grid;
  grid-template-columns: repeat(var(--explore-grid-cols, 3), minmax(0, 1fr));
  gap: 14px 10px;
}

@media (min-width: 960px) {
  .book-grid {
    grid-template-columns: repeat(auto-fill, minmax(136px, 1fr));
    gap: 18px 14px;
  }
}

.grid-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  cursor: pointer;
}

.grid-cover-wrap {
  position: relative;
  transition: transform 160ms var(--ease-standard);
}

.grid-card:hover .grid-cover-wrap {
  transform: translateY(-2px);
}

.grid-name {
  font-size: 13px;
  font-weight: 600;
  line-height: 1.3;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.grid-author {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* Load more footer */
.load-footer {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 16px 0 24px;
}

.footer-loading,
.footer-error {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--md-on-surface-variant);
}

.footer-end {
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
  opacity: 0.78;
}

.spin {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 600px) {
  .book-list {
    grid-template-columns: 1fr;
  }
}
</style>
