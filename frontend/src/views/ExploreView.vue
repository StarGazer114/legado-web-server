<template>
  <div class="explore-page">
    <!-- ============================================================
         CASE A: Drill-down Category / Single-Source Search View
         ============================================================ -->
    <template v-if="drilldown">
      <header class="explore-header sticky-bar">
        <div class="drill-head-left">
          <button class="icon-btn" aria-label="返回发现页" @click="closeDrilldown">
            <ArrowLeft :size="20" />
          </button>
          <div class="title-col">
            <h1 class="page-title compact">
              {{ drilldown.searchKeyword ? `搜索：${drilldown.searchKeyword}` : drilldown.kindTitle }}
            </h1>
            <span class="page-sub">{{ drilldown.sourceName }}</span>
          </div>
        </div>

        <div class="header-actions">
          <button
            v-if="drilldown.hasSearchUrl"
            class="icon-btn"
            title="在当前书源内搜索"
            aria-label="在当前书源内搜索"
            @click="toggleDrillSearch"
          >
            <Search :size="19" />
          </button>
          <button
            v-if="!drilldown.searchKeyword"
            class="icon-btn"
            title="切换此源其他分类"
            aria-label="切换此源其他分类"
            @click="openDrillKindSheet"
          >
            <ListFilter :size="19" />
          </button>
        </div>
      </header>

      <div v-if="drillSearchOpen" class="inline-search-bar">
        <Search :size="16" class="search-ico" />
        <input
          v-model="drillSearchInput"
          class="search-input"
          type="search"
          :placeholder="`在「${drilldown.sourceName}」内搜索书名或作者…`"
          @keydown.enter.prevent="submitDrillSearch"
        />
        <button class="btn btn-primary btn-sm" @click="submitDrillSearch">搜索</button>
      </div>

      <ExploreShowPanel
        :source-url="drilldown.sourceUrl"
        :explore-url="drilldown.searchKeyword ? null : drilldown.exploreUrl"
        :search-keyword="drilldown.searchKeyword || null"
        :layout-mode="layoutMode"
        :grid-count="gridCount"
        @toggle-layout="toggleLayoutMode"
        @select-book="selectedBook = $event"
      />
    </template>

    <!-- ============================================================
         CASE B: Main Discover Page (Dual Mode: Source List / Content)
         ============================================================ -->
    <template v-else>
      <header class="explore-header">
        <div class="title-col">
          <h1 class="page-title">发现</h1>
          <button
            v-if="mode === 'content' && activeSource"
            class="source-subtitle-btn"
            @click="sourceSheetOpen = true"
          >
            <span>{{ activeSource.bookSourceName }}</span>
            <ChevronDown :size="15" />
          </button>
          <span v-else class="page-sub">
            {{ selectedGroup || '全部' }} · {{ filteredSources.length }} 个发现源
          </span>
        </div>

        <div class="header-actions">
          <!-- Mode-specific Search -->
          <button
            v-if="mode === 'content' && activeSource?.hasSearchUrl"
            class="icon-btn"
            :class="{ 'is-active': contentSearchOpen }"
            title="搜索当前书源"
            aria-label="搜索当前书源"
            @click="toggleContentSearch"
          >
            <Search :size="19" />
          </button>
          <button
            v-else-if="mode === 'sources'"
            class="icon-btn"
            :class="{ 'is-active': sourceSearchOpen }"
            title="搜索发现书源"
            aria-label="搜索发现书源"
            @click="toggleSourceSearch"
          >
            <Search :size="19" />
          </button>

          <!-- Swap between Source List mode & Direct Content mode (ExploreMainRoute SwapHoriz) -->
          <button
            class="icon-btn"
            :title="mode === 'content' ? '切换为书源列表模式' : '切换为直接浏览模式'"
            :aria-label="mode === 'content' ? '切换为书源列表模式' : '切换为直接浏览模式'"
            @click="toggleMainMode"
          >
            <ArrowLeftRight :size="19" />
          </button>

          <!-- Content mode: Source & Layout sheet trigger -->
          <button
            v-if="mode === 'content'"
            class="icon-btn"
            title="切换书源与排版设置"
            aria-label="切换书源与排版设置"
            @click="sourceSheetOpen = true"
          >
            <SlidersHorizontal :size="19" />
          </button>
        </div>
      </header>

      <!-- Inline Search Bar for Source List mode -->
      <div v-if="mode === 'sources' && sourceSearchOpen" class="inline-search-bar">
        <Search :size="16" class="search-ico" />
        <input
          ref="sourceSearchInputRef"
          v-model="sourceSearchQuery"
          class="search-input"
          type="search"
          placeholder="搜索书源名称、分组或网址…"
        />
        <button v-if="sourceSearchQuery" class="clear-btn" aria-label="清空" @click="sourceSearchQuery = ''">
          <X :size="15" />
        </button>
      </div>

      <!-- Inline Single-Source Search Bar for Direct Content mode -->
      <div v-if="mode === 'content' && contentSearchOpen && activeSource" class="inline-search-bar">
        <Search :size="16" class="search-ico" />
        <input
          v-model="contentSearchInput"
          class="search-input"
          type="search"
          :placeholder="`在「${activeSource.bookSourceName}」内搜索书名或作者…`"
          @keydown.enter.prevent="submitContentSearch"
        />
        <button class="btn btn-primary btn-sm" @click="submitContentSearch">搜索</button>
        <button
          v-if="activeContentSearchKeyword"
          class="btn btn-outlined btn-sm"
          @click="clearContentSearch"
        >
          返回分类
        </button>
      </div>

      <!-- Empty state when no explore sources exist -->
      <div v-if="!loadingSources && allSources.length === 0" class="empty-hero surface-card">
        <Compass :size="36" class="empty-ico" />
        <h2>暂无可用的发现书源</h2>
        <p>请先在「设置 → 书源与订阅源管理」中导入并启用包含发现规则的书源，或从 WebDAV 恢复备份。</p>
        <router-link to="/settings/sources" class="btn btn-primary">前往书源管理</router-link>
      </div>

      <!-- ============================================================
           MODE 1: Source List Accordion Mode (ExploreScreen.kt 1:1 port)
           ============================================================ -->
      <template v-else-if="mode === 'sources'">
        <!-- Group Filter Chips -->
        <div v-if="groups.length > 0" class="group-chips-bar">
          <button
            class="group-chip"
            :class="{ active: selectedGroup === '' }"
            @click="selectGroup('')"
          >
            全部 ({{ totalSources }})
          </button>
          <button
            v-for="g in groups"
            :key="g.name"
            class="group-chip"
            :class="{ active: selectedGroup === g.name }"
            @click="selectGroup(g.name)"
          >
            {{ g.name }} ({{ g.count }})
          </button>
        </div>

        <div v-if="loadingSources && allSources.length === 0" class="center-loading">
          <Loader2 :size="24" class="spin" />
          <span>正在加载发现书源…</span>
        </div>

        <div v-else-if="filteredSources.length === 0" class="empty-hero surface-card">
          <Search :size="28" class="empty-ico" />
          <h3>没有找到匹配的发现书源</h3>
          <button class="btn btn-tonal btn-sm" @click="resetSourceFilters">重置筛选</button>
        </div>

        <div v-else class="source-accordion-list">
          <div
            v-for="src in visibleSources"
            :key="src.bookSourceUrl"
            class="source-block"
            :class="{ expanded: expandedSourceUrl === src.bookSourceUrl }"
          >
            <!-- Source Header Card (mirrors ExploreSourceHeader) -->
            <div
              class="source-header-card"
              role="button"
              tabindex="0"
              @click="toggleExpandSource(src)"
              @keydown.enter="toggleExpandSource(src)"
            >
              <div class="source-header-info">
                <span class="source-header-name">{{ src.bookSourceName }}</span>
                <span v-if="src.bookSourceGroup" class="source-header-group">{{ src.bookSourceGroup }}</span>
              </div>

              <div class="source-header-right" @click.stop>
                <div class="menu-anchor">
                  <button
                    class="icon-btn menu-btn"
                    title="书源操作"
                    aria-label="书源操作"
                    @click="toggleSourceMenu(src.bookSourceUrl)"
                  >
                    <MoreVertical :size="17" />
                  </button>

                  <div
                    v-if="openMenuSourceUrl === src.bookSourceUrl"
                    class="source-popup-menu surface-card"
                  >
                    <button class="popup-item" @click="openInContentMode(src)">
                      <Compass :size="15" /> <span>直接浏览此源</span>
                    </button>
                    <button v-if="src.hasSearchUrl" class="popup-item" @click="openSourceSearchPrompt(src)">
                      <Search :size="15" /> <span>源内搜书</span>
                    </button>
                    <button class="popup-item" @click="handleTopSource(src)">
                      <ArrowUpToLine :size="15" /> <span>置顶书源</span>
                    </button>
                    <button class="popup-item" @click="handleRefreshKinds(src)">
                      <RefreshCw :size="15" /> <span>刷新分类</span>
                    </button>
                    <button class="popup-item" @click="goToSourceEdit()">
                      <Edit3 :size="15" /> <span>管理书源</span>
                    </button>
                    <button class="popup-item danger" @click="handleDisableSource(src)">
                      <EyeOff :size="15" /> <span>关闭此源发现</span>
                    </button>
                  </div>
                </div>

                <Loader2
                  v-if="expandedSourceUrl === src.bookSourceUrl && loadingExpandedKinds"
                  :size="18"
                  class="spin chev-ico"
                />
                <ChevronRight
                  v-else
                  :size="18"
                  class="chev-ico"
                  :class="{ rotated: expandedSourceUrl === src.bookSourceUrl }"
                />
              </div>
            </div>

            <!-- Expanded 6-Column Flexbox Explore Kinds Grid (1:1 port of ExploreKindLayout.kt) -->
            <div
              v-if="expandedSourceUrl === src.bookSourceUrl"
              class="kinds-panel"
            >
              <div v-if="loadingExpandedKinds && expandedKinds.length === 0" class="kinds-loading">
                <Loader2 :size="16" class="spin" />
                <span>正在解析发现分类…</span>
              </div>

              <div v-else-if="expandedKinds.length === 0" class="kinds-empty">
                该书源未解析出可用分类
              </div>

              <div v-else class="kinds-rows">
                <div
                  v-for="(row, rIdx) in expandedKindRows"
                  :key="rIdx"
                  class="kind-flex-row"
                >
                  <template v-for="(cell, cIdx) in row" :key="`${rIdx}-${cIdx}`">
                    <!-- Section Header (url empty) -->
                    <div
                      v-if="isSectionHeaderKind(cell.kind)"
                      class="kind-header-chip"
                      :style="{ gridColumn: `span ${cell.span}` }"
                    >
                      {{ cell.kind.displayName || cell.kind.title }}
                    </div>

                    <!-- Interactive Text Input Kind -->
                    <div
                      v-else-if="cell.kind.type === 'text'"
                      class="kind-input-wrap"
                      :style="{ gridColumn: `span ${cell.span}` }"
                    >
                      <input
                        v-model="kindDraftValues[cell.kind.title]"
                        class="kind-text-input"
                        :placeholder="cell.kind.displayName || cell.kind.title"
                        @keydown.enter="runKindAction(src.bookSourceUrl, cell.kind)"
                      />
                    </div>

                    <!-- Interactive Select Kind -->
                    <div
                      v-else-if="cell.kind.type === 'select' && cell.kind.chars?.length"
                      class="kind-select-wrap"
                      :style="{ gridColumn: `span ${cell.span}` }"
                    >
                      <select
                        class="kind-select"
                        :value="kindDraftValues[cell.kind.title] ?? cell.kind.value ?? cell.kind.default ?? ''"
                        @change="onSelectKindChange(src.bookSourceUrl, cell.kind, ($event.target as HTMLSelectElement).value)"
                      >
                        <option v-for="opt in cell.kind.chars" :key="opt" :value="opt">
                          {{ cell.kind.displayName || cell.kind.title }}: {{ opt }}
                        </option>
                      </select>
                    </div>

                    <!-- Interactive Button / Toggle Kind -->
                    <button
                      v-else-if="cell.kind.type === 'button' || cell.kind.type === 'toggle'"
                      class="kind-card-btn is-action"
                      :style="{ gridColumn: `span ${cell.span}` }"
                      @click="runKindAction(src.bookSourceUrl, cell.kind)"
                    >
                      {{ cell.kind.displayName || cell.kind.title }}
                    </button>

                    <!-- Standard URL Category Chip -->
                    <button
                      v-else
                      class="kind-card-btn"
                      :style="{ gridColumn: `span ${cell.span}` }"
                      @click="openDrilldown(src, cell.kind)"
                    >
                      {{ cell.kind.displayName || cell.kind.title }}
                    </button>
                  </template>
                </div>
              </div>
            </div>
          </div>

          <div v-if="filteredSources.length > renderLimit" class="load-more-sources">
            <button class="btn btn-tonal btn-sm" @click="renderLimit += 80">
              展开更多书源（已显示 {{ visibleSources.length }} / {{ filteredSources.length }}）
            </button>
          </div>
        </div>
      </template>

      <!-- ============================================================
           MODE 2: Direct Content Mode (ExploreMainRoute showContent=true)
           ============================================================ -->
      <template v-else>
        <!-- Category Tab Strip + Trailing Kind Sheet Button (mirrors AppTabRow) -->
        <div v-if="!activeContentSearchKeyword" class="kind-tab-strip">
          <div class="tab-scroll">
            <button
              v-for="k in contentLoadableKinds"
              :key="exploreKindKey(k)"
              class="kind-tab-pill"
              :class="{ active: activeContentKind && exploreKindKey(activeContentKind) === exploreKindKey(k) }"
              @click="selectContentKind(k)"
            >
              {{ k.displayName || k.title }}
            </button>
          </div>

          <button
            class="tab-all-btn"
            title="选择或搜索全部分类"
            aria-label="选择或搜索全部分类"
            @click="kindSheetOpen = true"
          >
            <ListFilter :size="18" />
          </button>
        </div>

        <div v-if="loadingContentKinds && contentLoadableKinds.length === 0" class="center-loading">
          <Loader2 :size="24" class="spin" />
          <span>正在解析「{{ activeSource?.bookSourceName }}」分类…</span>
        </div>

        <div
          v-else-if="!activeContentSearchKeyword && contentLoadableKinds.length === 0"
          class="empty-hero surface-card"
        >
          <Compass :size="30" class="empty-ico" />
          <h3>当前书源暂无可浏览的发现分类</h3>
          <p v-if="contentKindsError">{{ contentKindsError }}</p>
          <div class="empty-btn-row">
            <button class="btn btn-tonal btn-sm" @click="loadContentSourceKinds(true)">重新解析</button>
            <button class="btn btn-primary btn-sm" @click="sourceSheetOpen = true">切换其他书源</button>
          </div>
        </div>

        <ExploreShowPanel
          v-else-if="activeSource && (activeContentSearchKeyword || activeContentKind?.url)"
          :source-url="activeSource.bookSourceUrl"
          :explore-url="activeContentSearchKeyword ? null : activeContentKind?.url"
          :search-keyword="activeContentSearchKeyword || null"
          :layout-mode="layoutMode"
          :grid-count="gridCount"
          @toggle-layout="toggleLayoutMode"
          @select-book="selectedBook = $event"
        />
      </template>
    </template>

    <!-- Sheets & Book Detail Modal -->
    <ExploreSourceSelectSheet
      :show="sourceSheetOpen"
      :sources="allSources"
      :selected-source-url="activeSourceUrl"
      :layout-mode="layoutMode"
      :grid-count="gridCount"
      @close="sourceSheetOpen = false"
      @select="onSelectContentSource"
      @toggle-layout="toggleLayoutMode"
      @update:grid-count="setGridCount"
    />

    <ExploreKindSelectSheet
      :show="kindSheetOpen"
      :source-name="kindSheetSourceName"
      :kinds="kindSheetKinds"
      :selected-kind-url="kindSheetSelectedUrl"
      :selected-kind-title="kindSheetSelectedTitle"
      :loading="loadingContentKinds"
      @close="kindSheetOpen = false"
      @select="onKindSheetSelect"
      @refresh="onKindSheetRefresh"
    />

    <ExploreBookDetailModal
      :book="selectedBook"
      @close="selectedBook = null"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowLeft,
  ArrowLeftRight,
  ArrowUpToLine,
  ChevronDown,
  ChevronRight,
  Compass,
  Edit3,
  EyeOff,
  ListFilter,
  Loader2,
  MoreVertical,
  RefreshCw,
  Search,
  SlidersHorizontal,
  X,
} from 'lucide-vue-next'
import ExploreBookDetailModal from '@/components/ExploreBookDetailModal.vue'
import ExploreKindSelectSheet from '@/components/ExploreKindSelectSheet.vue'
import ExploreShowPanel from '@/components/ExploreShowPanel.vue'
import ExploreSourceSelectSheet from '@/components/ExploreSourceSelectSheet.vue'
import { api } from '@/api/client'
import { useToastStore } from '@/stores/toast'
import type {
  ExploreBookItem,
  ExploreGroupCount,
  ExploreKindItem,
  ExploreSourceItem,
} from '@/types'
import {
  calculateExploreKindRows,
  exploreKindKey,
  isSectionHeaderKind,
  loadableExploreKinds,
} from '@/utils/exploreLayout'

defineOptions({ name: 'ExploreView' })

const SOURCES_CACHE_KEY = 'legado_explore_sources_v1'
const PREFS_KEY = 'legado_explore_prefs_v1'

interface ExplorePrefs {
  mode: 'sources' | 'content'
  selectedSourceUrl: string | null
  kindSelections: Record<string, string>
  layoutMode: 'list' | 'grid'
  gridCount: number
}

function loadPrefs(): ExplorePrefs {
  try {
    const raw = localStorage.getItem(PREFS_KEY)
    if (raw) {
      const p = JSON.parse(raw)
      return {
        mode: p.mode === 'content' ? 'content' : 'sources',
        selectedSourceUrl: typeof p.selectedSourceUrl === 'string' ? p.selectedSourceUrl : null,
        kindSelections: typeof p.kindSelections === 'object' && p.kindSelections ? p.kindSelections : {},
        layoutMode: p.layoutMode === 'grid' ? 'grid' : 'list',
        gridCount: typeof p.gridCount === 'number' ? Math.max(2, Math.min(5, p.gridCount)) : 3,
      }
    }
  } catch {
    // ignore
  }
  return {
    mode: 'sources',
    selectedSourceUrl: null,
    kindSelections: {},
    layoutMode: 'list',
    gridCount: 3,
  }
}

const router = useRouter()
const toast = useToastStore()

const savedPrefs = loadPrefs()
const mode = ref<'sources' | 'content'>(savedPrefs.mode)
const layoutMode = ref<'list' | 'grid'>(savedPrefs.layoutMode)
const gridCount = ref<number>(savedPrefs.gridCount)
const activeSourceUrl = ref<string | null>(savedPrefs.selectedSourceUrl)
const kindSelections = reactive<Record<string, string>>({ ...savedPrefs.kindSelections })

function persistPrefs() {
  try {
    localStorage.setItem(
      PREFS_KEY,
      JSON.stringify({
        mode: mode.value,
        selectedSourceUrl: activeSourceUrl.value,
        kindSelections,
        layoutMode: layoutMode.value,
        gridCount: gridCount.value,
      }),
    )
  } catch {
    // ignore
  }
}

// Sources & groups state (with SWR cache hydration)
const allSources = ref<ExploreSourceItem[]>([])
const groups = ref<ExploreGroupCount[]>([])
const totalSources = ref(0)
const loadingSources = ref(false)
const selectedGroup = ref('')
const sourceSearchOpen = ref(false)
const sourceSearchQuery = ref('')
const sourceSearchInputRef = ref<HTMLInputElement>()
const renderLimit = ref(80)

// Source List accordion state
const expandedSourceUrl = ref<string | null>(null)
const kindsCache = reactive<Record<string, ExploreKindItem[]>>({})
const loadingExpandedKinds = ref(false)
const openMenuSourceUrl = ref<string | null>(null)
const kindDraftValues = reactive<Record<string, string>>({})

// Drilldown state (opening a category or search from Source List mode)
interface DrilldownState {
  sourceUrl: string
  sourceName: string
  hasSearchUrl: boolean
  kindTitle: string
  exploreUrl: string | null
  searchKeyword: string | null
}
const drilldown = ref<DrilldownState | null>(null)
const drillSearchOpen = ref(false)
const drillSearchInput = ref('')

// Direct Content mode state
const loadingContentKinds = ref(false)
const contentKindsError = ref<string | null>(null)
const contentSearchOpen = ref(false)
const contentSearchInput = ref('')
const activeContentSearchKeyword = ref('')

// Sheets & Detail Modal
const sourceSheetOpen = ref(false)
const kindSheetOpen = ref(false)
const selectedBook = ref<ExploreBookItem | null>(null)

// Hydrate sources immediately from localStorage SWR cache
try {
  const cached = localStorage.getItem(SOURCES_CACHE_KEY)
  if (cached) {
    const parsed = JSON.parse(cached)
    if (Array.isArray(parsed?.sources)) {
      allSources.value = parsed.sources
      groups.value = parsed.groups || []
      totalSources.value = parsed.total || parsed.sources.length
    }
  }
} catch {
  // ignore
}

const filteredSources = computed(() => {
  const grp = selectedGroup.value
  const q = sourceSearchQuery.value.trim().toLowerCase()
  return allSources.value.filter(s => {
    if (grp) {
      const parts = (s.bookSourceGroup || '')
        .split(/[,，;\s]+/)
        .map(x => x.trim())
        .filter(Boolean)
      if (!parts.includes(grp)) return false
    }
    if (q) {
      return (
        s.bookSourceName.toLowerCase().includes(q) ||
        s.bookSourceUrl.toLowerCase().includes(q) ||
        (s.bookSourceGroup || '').toLowerCase().includes(q)
      )
    }
    return true
  })
})

const visibleSources = computed(() => filteredSources.value.slice(0, renderLimit.value))

const activeSource = computed<ExploreSourceItem | null>(() => {
  if (allSources.value.length === 0) return null
  if (activeSourceUrl.value) {
    const hit = allSources.value.find(s => s.bookSourceUrl === activeSourceUrl.value)
    if (hit) return hit
  }
  return allSources.value[0] || null
})

const expandedKinds = computed(() =>
  expandedSourceUrl.value ? kindsCache[expandedSourceUrl.value] || [] : [],
)

const expandedKindRows = computed(() => calculateExploreKindRows(expandedKinds.value, 6))

const contentAllKinds = computed(() =>
  activeSource.value ? kindsCache[activeSource.value.bookSourceUrl] || [] : [],
)

const contentLoadableKinds = computed(() => loadableExploreKinds(contentAllKinds.value))

const activeContentKind = computed<ExploreKindItem | null>(() => {
  const list = contentLoadableKinds.value
  if (list.length === 0) return null
  const srcUrl = activeSource.value?.bookSourceUrl
  const savedKey = srcUrl ? kindSelections[srcUrl] : undefined
  if (savedKey) {
    const hit = list.find(k => exploreKindKey(k) === savedKey)
    if (hit) return hit
  }
  return list[0]
})

// Kind Sheet bindings (works in both Content mode and Drilldown mode)
const kindSheetSourceName = computed(() =>
  drilldown.value ? drilldown.value.sourceName : activeSource.value?.bookSourceName,
)
const kindSheetKinds = computed(() => {
  const url = drilldown.value ? drilldown.value.sourceUrl : activeSource.value?.bookSourceUrl
  return url ? kindsCache[url] || [] : []
})
const kindSheetSelectedUrl = computed(() =>
  drilldown.value ? drilldown.value.exploreUrl : activeContentKind.value?.url,
)
const kindSheetSelectedTitle = computed(() =>
  drilldown.value ? drilldown.value.kindTitle : activeContentKind.value?.title,
)

async function fetchSources() {
  loadingSources.value = true
  try {
    const res = await api.getExploreSources()
    if (res.isSuccess && res.data) {
      allSources.value = res.data.sources
      groups.value = res.data.groups
      totalSources.value = res.data.total
      try {
        localStorage.setItem(SOURCES_CACHE_KEY, JSON.stringify(res.data))
      } catch {
        // ignore quota
      }
      if (!activeSourceUrl.value && allSources.value.length > 0) {
        activeSourceUrl.value = allSources.value[0].bookSourceUrl
        persistPrefs()
      }
    }
  } catch {
    // keep cached list if any
  } finally {
    loadingSources.value = false
  }
}

async function fetchKindsFor(sourceUrl: string, refresh = false): Promise<ExploreKindItem[]> {
  if (!refresh && kindsCache[sourceUrl]) return kindsCache[sourceUrl]
  const res = await api.getExploreKinds(sourceUrl, refresh)
  if (res.isSuccess && Array.isArray(res.data)) {
    kindsCache[sourceUrl] = res.data
    res.data.forEach(k => {
      if (k.value != null) kindDraftValues[k.title] = k.value
      else if (k.default != null && !(k.title in kindDraftValues)) kindDraftValues[k.title] = k.default
    })
    return res.data
  }
  throw new Error(res.errorMsg || '分类解析失败')
}

async function toggleExpandSource(src: ExploreSourceItem) {
  openMenuSourceUrl.value = null
  if (expandedSourceUrl.value === src.bookSourceUrl) {
    expandedSourceUrl.value = null
    return
  }
  expandedSourceUrl.value = src.bookSourceUrl
  if (!kindsCache[src.bookSourceUrl]) {
    loadingExpandedKinds.value = true
    try {
      await fetchKindsFor(src.bookSourceUrl)
    } catch (err: any) {
      toast.show(err?.message || '解析发现分类失败', 'error')
    } finally {
      loadingExpandedKinds.value = false
    }
  }
}

async function loadContentSourceKinds(refresh = false) {
  const src = activeSource.value
  if (!src) return
  contentKindsError.value = null
  if (!refresh && kindsCache[src.bookSourceUrl]) return
  loadingContentKinds.value = true
  try {
    await fetchKindsFor(src.bookSourceUrl, refresh)
  } catch (err: any) {
    contentKindsError.value = err?.message || '解析分类失败'
  } finally {
    loadingContentKinds.value = false
  }
}

function toggleMainMode() {
  openMenuSourceUrl.value = null
  mode.value = mode.value === 'content' ? 'sources' : 'content'
  persistPrefs()
  if (mode.value === 'content') {
    loadContentSourceKinds(false)
  }
}

function openInContentMode(src: ExploreSourceItem) {
  openMenuSourceUrl.value = null
  activeSourceUrl.value = src.bookSourceUrl
  activeContentSearchKeyword.value = ''
  contentSearchOpen.value = false
  mode.value = 'content'
  persistPrefs()
  loadContentSourceKinds(false)
}

function onSelectContentSource(src: ExploreSourceItem) {
  activeSourceUrl.value = src.bookSourceUrl
  activeContentSearchKeyword.value = ''
  contentSearchOpen.value = false
  persistPrefs()
  loadContentSourceKinds(false)
}

function selectContentKind(kind: ExploreKindItem) {
  const srcUrl = activeSource.value?.bookSourceUrl
  if (!srcUrl) return
  kindSelections[srcUrl] = exploreKindKey(kind)
  activeContentSearchKeyword.value = ''
  persistPrefs()
}

function openDrilldown(src: ExploreSourceItem, kind: ExploreKindItem) {
  if (!kind.url) return
  drillSearchOpen.value = false
  drillSearchInput.value = ''
  drilldown.value = {
    sourceUrl: src.bookSourceUrl,
    sourceName: src.bookSourceName,
    hasSearchUrl: src.hasSearchUrl,
    kindTitle: kind.displayName || kind.title,
    exploreUrl: kind.url,
    searchKeyword: null,
  }
}

function openSourceSearchPrompt(src: ExploreSourceItem) {
  openMenuSourceUrl.value = null
  drilldown.value = {
    sourceUrl: src.bookSourceUrl,
    sourceName: src.bookSourceName,
    hasSearchUrl: src.hasSearchUrl,
    kindTitle: '源内搜书',
    exploreUrl: null,
    searchKeyword: null,
  }
  drillSearchOpen.value = true
  drillSearchInput.value = ''
}

function closeDrilldown() {
  drilldown.value = null
  drillSearchOpen.value = false
}

function toggleDrillSearch() {
  drillSearchOpen.value = !drillSearchOpen.value
}

function submitDrillSearch() {
  const kw = drillSearchInput.value.trim()
  if (!kw || !drilldown.value) return
  drilldown.value = {
    ...drilldown.value,
    searchKeyword: kw,
  }
}

async function openDrillKindSheet() {
  if (!drilldown.value) return
  if (!kindsCache[drilldown.value.sourceUrl]) {
    try {
      await fetchKindsFor(drilldown.value.sourceUrl)
    } catch {
      // ignore
    }
  }
  kindSheetOpen.value = true
}

function onKindSheetSelect(kind: ExploreKindItem) {
  if (!kind.url) return
  if (drilldown.value) {
    drilldown.value = {
      ...drilldown.value,
      kindTitle: kind.displayName || kind.title,
      exploreUrl: kind.url,
      searchKeyword: null,
    }
  } else {
    selectContentKind(kind)
  }
}

async function onKindSheetRefresh() {
  const url = drilldown.value ? drilldown.value.sourceUrl : activeSource.value?.bookSourceUrl
  if (!url) return
  loadingContentKinds.value = true
  try {
    await fetchKindsFor(url, true)
    toast.show('分类缓存已刷新', 'info')
  } catch (err: any) {
    toast.show(err?.message || '刷新失败', 'error')
  } finally {
    loadingContentKinds.value = false
  }
}

function toggleSourceSearch() {
  sourceSearchOpen.value = !sourceSearchOpen.value
  if (sourceSearchOpen.value) {
    nextTick(() => sourceSearchInputRef.value?.focus())
  } else {
    sourceSearchQuery.value = ''
  }
}

function toggleContentSearch() {
  contentSearchOpen.value = !contentSearchOpen.value
  if (!contentSearchOpen.value) {
    activeContentSearchKeyword.value = ''
    contentSearchInput.value = ''
  }
}

function submitContentSearch() {
  const kw = contentSearchInput.value.trim()
  if (!kw) return
  activeContentSearchKeyword.value = kw
}

function clearContentSearch() {
  activeContentSearchKeyword.value = ''
  contentSearchInput.value = ''
}

function selectGroup(group: string) {
  selectedGroup.value = group
  renderLimit.value = 80
}

function resetSourceFilters() {
  selectedGroup.value = ''
  sourceSearchQuery.value = ''
  renderLimit.value = 80
}

function toggleSourceMenu(sourceUrl: string) {
  openMenuSourceUrl.value = openMenuSourceUrl.value === sourceUrl ? null : sourceUrl
}

async function handleTopSource(src: ExploreSourceItem) {
  openMenuSourceUrl.value = null
  const res = await api.topExploreSource(src.bookSourceUrl)
  if (res.isSuccess) {
    toast.show(`已置顶「${src.bookSourceName}」`, 'info')
    await fetchSources()
  }
}

async function handleRefreshKinds(src: ExploreSourceItem) {
  openMenuSourceUrl.value = null
  expandedSourceUrl.value = src.bookSourceUrl
  loadingExpandedKinds.value = true
  try {
    await fetchKindsFor(src.bookSourceUrl, true)
    toast.show(`已刷新「${src.bookSourceName}」分类`, 'info')
  } catch (err: any) {
    toast.show(err?.message || '刷新失败', 'error')
  } finally {
    loadingExpandedKinds.value = false
  }
}

async function handleDisableSource(src: ExploreSourceItem) {
  openMenuSourceUrl.value = null
  const res = await api.disableExploreSource(src.bookSourceUrl)
  if (res.isSuccess) {
    if (expandedSourceUrl.value === src.bookSourceUrl) expandedSourceUrl.value = null
    toast.show(`已关闭「${src.bookSourceName}」的发现展示`, 'info')
    await fetchSources()
  }
}

function goToSourceEdit() {
  openMenuSourceUrl.value = null
  router.push('/settings/sources')
}

async function runKindAction(sourceUrl: string, kind: ExploreKindItem) {
  try {
    const res = await api.runExploreKindAction(sourceUrl, kind.title, kind.action, { ...kindDraftValues })
    if (res.isSuccess && Array.isArray(res.data)) {
      kindsCache[sourceUrl] = res.data
      toast.show(`已执行「${kind.displayName || kind.title}」`, 'info')
    } else {
      toast.show(res.errorMsg || '操作失败', 'error')
    }
  } catch (err: any) {
    toast.show(err?.message || '操作失败', 'error')
  }
}

function onSelectKindChange(sourceUrl: string, kind: ExploreKindItem, value: string) {
  kindDraftValues[kind.title] = value
  runKindAction(sourceUrl, kind)
}

function toggleLayoutMode() {
  layoutMode.value = layoutMode.value === 'grid' ? 'list' : 'grid'
  persistPrefs()
}

function setGridCount(count: number) {
  gridCount.value = Math.max(2, Math.min(5, count))
  persistPrefs()
}

function closeMenusOnDocClick() {
  if (openMenuSourceUrl.value) openMenuSourceUrl.value = null
}

watch(
  () => [mode.value, activeSource.value?.bookSourceUrl],
  ([curMode]) => {
    if (curMode === 'content') {
      loadContentSourceKinds(false)
    }
  },
)

onMounted(async () => {
  document.addEventListener('click', closeMenusOnDocClick)
  await fetchSources()
  if (mode.value === 'content' && activeSource.value) {
    loadContentSourceKinds(false)
  }
})

onBeforeUnmount(() => {
  document.removeEventListener('click', closeMenusOnDocClick)
})
</script>

<style scoped>
.explore-page {
  max-width: 1180px;
  margin: 0 auto;
  padding: 20px 24px 48px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.explore-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.explore-header.sticky-bar {
  position: sticky;
  top: 0;
  z-index: 20;
  padding: 8px 0;
  margin: -8px 0 0;
  background: color-mix(in srgb, var(--md-surface) 92%, transparent);
  backdrop-filter: blur(12px);
}

.drill-head-left {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.title-col {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.page-title {
  margin: 0;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: -0.02em;
  line-height: 1.2;
}

.page-title.compact {
  font-size: 19px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.page-sub {
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
}

.source-subtitle-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px 2px 0;
  border: none;
  background: transparent;
  color: var(--md-primary);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  max-width: 260px;
}

.source-subtitle-btn span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.header-actions .icon-btn.is-active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.inline-search-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 12px;
  border-radius: 999px;
  background: var(--md-surface-container-low);
  border: 1px solid var(--md-outline-variant);
}

.search-ico {
  color: var(--md-on-surface-variant);
  flex-shrink: 0;
}

.search-input {
  flex: 1;
  min-width: 0;
  border: none;
  background: transparent;
  color: var(--md-on-surface);
  font-size: 14px;
  outline: none;
  height: 30px;
}

.clear-btn {
  border: none;
  background: transparent;
  color: var(--md-on-surface-variant);
  display: inline-flex;
  cursor: pointer;
}

/* Group chips */
.group-chips-bar {
  display: flex;
  gap: 8px;
  overflow-x: auto;
  padding: 2px 0 4px;
  scrollbar-width: none;
}

.group-chips-bar::-webkit-scrollbar {
  display: none;
}

.group-chip {
  flex-shrink: 0;
  padding: 6px 14px;
  border-radius: 999px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  color: var(--md-on-surface-variant);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 140ms, color 140ms, border-color 140ms;
}

.group-chip.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  border-color: transparent;
  font-weight: 600;
}

/* Source Accordion List (mirrors ExploreScreen.kt) */
.source-accordion-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.source-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.source-header-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 14px 14px 14px 18px;
  border-radius: 16px;
  background: var(--md-surface-container-low);
  border: 1px solid color-mix(in srgb, var(--md-outline-variant) 60%, transparent);
  cursor: pointer;
  transition: background-color 180ms var(--ease-standard), border-color 180ms;
}

.source-header-card:hover {
  background: var(--md-surface-container);
}

.source-block.expanded .source-header-card {
  background: var(--md-secondary-container, var(--md-primary-container));
  border-color: transparent;
}

.source-block.expanded .source-header-name {
  color: var(--md-primary);
}

.source-header-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.source-header-name {
  font-size: 15px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.source-header-group {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.source-header-right {
  display: flex;
  align-items: center;
  gap: 2px;
  flex-shrink: 0;
}

.chev-ico {
  color: var(--md-on-surface-variant);
  transition: transform 200ms var(--ease-standard);
}

.chev-ico.rotated {
  transform: rotate(90deg);
  color: var(--md-primary);
}

.menu-anchor {
  position: relative;
}

.menu-btn {
  width: 32px;
  height: 32px;
}

.source-popup-menu {
  position: absolute;
  right: 0;
  top: 36px;
  z-index: 40;
  min-width: 156px;
  padding: 6px;
  border-radius: 16px;
  background: var(--md-surface-elevated);
  border: 1px solid var(--md-outline-variant);
  box-shadow: 0 12px 32px rgba(0, 0, 0, 0.22);
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.popup-item {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 9px 11px;
  border-radius: 10px;
  border: none;
  background: transparent;
  color: var(--md-on-surface);
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}

.popup-item:hover {
  background: var(--md-surface-container);
}

.popup-item.danger {
  color: var(--md-error, #ba1a1a);
}

/* Expanded 6-Column Flex Kinds Panel */
.kinds-panel {
  padding: 4px 4px 10px;
}

.kinds-loading,
.kinds-empty {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 14px 10px;
  font-size: 13px;
  color: var(--md-on-surface-variant);
}

.kinds-rows {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.kind-flex-row {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
}

.kind-header-chip {
  padding: 6px 6px 2px;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--md-primary);
  letter-spacing: 0.02em;
}

.kind-card-btn {
  padding: 10px 10px;
  border-radius: 12px;
  border: 1px solid color-mix(in srgb, var(--md-outline-variant) 55%, transparent);
  background: var(--md-surface-container-low);
  color: var(--md-on-surface);
  font-size: 13px;
  font-weight: 500;
  text-align: center;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  transition: background-color 140ms, border-color 140ms, transform 120ms;
}

.kind-card-btn:hover {
  background: var(--md-surface-container);
  border-color: color-mix(in srgb, var(--md-primary) 40%, transparent);
}

.kind-card-btn:active {
  transform: scale(0.98);
}

.kind-card-btn.is-action {
  background: color-mix(in srgb, var(--md-primary-container) 55%, transparent);
  color: var(--md-on-primary-container);
}

.kind-input-wrap,
.kind-select-wrap {
  display: flex;
}

.kind-text-input,
.kind-select {
  width: 100%;
  padding: 8px 10px;
  border-radius: 12px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface);
  color: var(--md-on-surface);
  font-size: 13px;
}

.load-more-sources {
  display: flex;
  justify-content: center;
  padding: 10px 0 20px;
}

/* Direct Content Mode: Category Tab Strip (mirrors AppTabRow) */
.kind-tab-strip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 0;
  border-bottom: 1px solid color-mix(in srgb, var(--md-outline-variant) 55%, transparent);
}

.tab-scroll {
  flex: 1;
  min-width: 0;
  display: flex;
  gap: 6px;
  overflow-x: auto;
  padding: 2px 0 6px;
  scrollbar-width: none;
}

.tab-scroll::-webkit-scrollbar {
  display: none;
}

.kind-tab-pill {
  flex-shrink: 0;
  padding: 7px 14px;
  border-radius: 999px;
  border: none;
  background: var(--md-surface-container-low);
  color: var(--md-on-surface-variant);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 150ms, color 150ms;
}

.kind-tab-pill:hover {
  background: var(--md-surface-container);
  color: var(--md-on-surface);
}

.kind-tab-pill.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  font-weight: 650;
}

.tab-all-btn {
  flex-shrink: 0;
  width: 36px;
  height: 36px;
  margin-bottom: 4px;
  border-radius: 50%;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  color: var(--md-on-surface-variant);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.tab-all-btn:hover {
  background: var(--md-surface-container);
  color: var(--md-on-surface);
}

.center-loading {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 64px 20px;
  color: var(--md-on-surface-variant);
  font-size: 13.5px;
}

.empty-hero {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 10px;
  padding: 48px 24px;
  border-radius: 22px;
}

.empty-ico {
  color: var(--md-primary);
  opacity: 0.8;
}

.empty-hero h2,
.empty-hero h3 {
  margin: 0;
  font-size: 17px;
}

.empty-hero p {
  margin: 0;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
  max-width: 380px;
  line-height: 1.55;
}

.empty-btn-row {
  display: flex;
  gap: 10px;
  margin-top: 4px;
}

.spin {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 768px) {
  .explore-page {
    padding: 14px 16px 32px;
  }

  .page-title {
    font-size: 23px;
  }
}
</style>
