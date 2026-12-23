<template>
  <div class="home-page">
    <!-- MD3 Flexible Top Header -->
    <header class="home-top">
      <div>
        <h1 class="home-title">首页</h1>
        <p class="home-sub">
          <span v-if="dashboard">{{ dashboard.totalBooks }} 本藏书</span>
          <span v-if="dashboard?.lastSyncMessage && dashboard.lastSyncMessage !== '尚未同步'">
            · {{ dashboard.lastSyncMessage }}
          </span>
        </p>
      </div>
      <div class="home-top-actions">
        <button
          class="icon-btn"
          title="同步 WebDAV 阅读进度"
          aria-label="同步阅读进度"
          :disabled="syncing"
          @click="quickSync"
        >
          <RefreshCw :size="19" :stroke-width="1.8" :class="{ spin: syncing }" />
        </button>
        <button
          class="icon-btn"
          title="首页仪表盘设置"
          aria-label="首页仪表盘设置"
          @click="showCustomize = true"
        >
          <SlidersHorizontal :size="19" :stroke-width="1.8" />
        </button>
      </div>
    </header>

    <!-- Optional Bookshelf Header Showcase (Diagonal Cover Wall / Dimensional 3D Shelf) -->
    <BookshelfHeaderShowcase
      v-if="prefs.headerStyle !== 'hidden' && recentBooks.length > 0"
      :style="prefs.headerStyle"
      :books="recentBooks"
      @open="openBook"
    />

    <!-- Main MD3 Dashboard Grid -->
    <div class="dashboard-grid">
      <div class="dash-col">
        <!-- 1. Recent Reading Stacked Cover Card -->
        <RecentBookStackCard
          v-if="hasSection('recentBook')"
          :books="recentBooks"
          @open="openBook"
        />

        <!-- 2. Two-column Statistic Cards (Total Read Books + Total Reading Time) -->
        <div
          v-if="hasSection('totalReadBooks') || hasSection('totalReadTime')"
          class="stats-row"
        >
          <button
            v-if="hasSection('totalReadBooks')"
            class="stat-card"
            @click="router.push('/bookshelf')"
          >
            <BarChart3 :size="20" class="stat-ico" />
            <div class="stat-body">
              <div class="stat-label">累计阅读书籍</div>
              <div class="stat-val-row">
                <span class="stat-val">{{ dashboard?.totalReadBooks ?? 0 }}</span>
                <span class="stat-unit">本</span>
              </div>
            </div>
          </button>

          <button
            v-if="hasSection('totalReadTime')"
            class="stat-card"
            @click="toast.show(`今日已阅读 ${todayMinutes} 分钟`)"
          >
            <Clock :size="20" class="stat-ico" />
            <div class="stat-body">
              <div class="stat-label">累计阅读时长</div>
              <div class="stat-val-row">
                <span class="stat-val">{{ totalHoursText }}</span>
                <span class="stat-unit">小时</span>
              </div>
            </div>
          </button>
        </div>

        <!-- 3. Recent Books Horizontal Cover Strip -->
        <section
          v-if="hasSection('recentBooks') && recentBooks.length > 0"
          class="recent-strip-card"
        >
          <div class="strip-head">
            <span>最近打开</span>
            <router-link to="/bookshelf" class="strip-all">全部书架 →</router-link>
          </div>
          <div class="strip-scroll">
            <button
              v-for="b in recentBooks"
              :key="b.bookUrl"
              class="strip-book"
              :title="b.name"
              @click="openBook(b)"
            >
              <div class="strip-cover">
                <BookCover
                  :name="b.name"
                  :author="b.author"
                  :cover-url="b.coverUrl"
                  :progress-percent="Math.round(b.progress * 100)"
                  compact
                />
              </div>
              <span class="strip-name">{{ b.name }}</span>
            </button>
          </div>
        </section>
      </div>

      <div class="dash-col">
        <!-- 4. Today Reading Goal Semi-Circle Card -->
        <SemiCircleGoalCard
          v-if="hasSection('dailyGoal')"
          :today-read-time-millis="dashboard?.todayReadTimeMillis ?? 0"
          :goal-minutes="dashboard?.dailyGoalMinutes ?? 30"
          :saving="savingGoal"
          @update-goal="onUpdateGoal"
        />

        <!-- 5. WebDAV Backup & Sync Quick Action Card -->
        <section v-if="hasSection('webDavBackup')" class="backup-card">
          <div class="backup-head">
            <Cloud :size="20" class="backup-ico" />
            <div class="backup-meta">
              <h2>WebDAV 备份与同步</h2>
              <p>{{ backupSubtitle }}</p>
            </div>
            <RefreshCw v-if="backupBusy" :size="17" class="spin muted-ico" />
          </div>

          <div class="backup-actions">
            <button class="tonal-action" :disabled="backupBusy" @click="quickBackup">
              <CloudUpload :size="16" />
              <span>备份</span>
            </button>
            <button class="tonal-action" :disabled="backupBusy" @click="openRestorePicker">
              <CloudDownload :size="16" />
              <span>恢复</span>
            </button>
            <button class="tonal-action" @click="router.push('/settings/sync')">
              <Settings :size="16" />
              <span>设置</span>
            </button>
          </div>
        </section>
      </div>
    </div>

    <!-- Home Dashboard Customize Drawer (replicates HomeDashboardSettingsSheet) -->
    <Teleport to="body">
      <div v-if="showCustomize" class="drawer-mask" @click.self="showCustomize = false">
        <aside class="custom-drawer surface-card" role="dialog" aria-label="首页仪表盘设置">
          <div class="drawer-head">
            <h3>首页仪表盘设置</h3>
            <button class="icon-btn" aria-label="关闭" @click="showCustomize = false">
              <X :size="18" />
            </button>
          </div>

          <div class="drawer-body">
            <div class="pref-group">
              <div class="pref-label">顶部书架展示头</div>
              <div class="style-seg">
                <button
                  v-for="opt in headerStyleOptions"
                  :key="opt.id"
                  :class="{ active: prefs.headerStyle === opt.id }"
                  @click="setHeaderStyle(opt.id)"
                >
                  {{ opt.label }}
                </button>
              </div>
            </div>

            <div class="pref-group">
              <div class="pref-label">显示模块</div>
              <div class="toggle-list">
                <label v-for="sec in sectionDefinitions" :key="sec.id" class="toggle-item">
                  <span>{{ sec.label }}</span>
                  <input
                    type="checkbox"
                    :checked="hasSection(sec.id)"
                    @change="toggleSection(sec.id, ($event.target as HTMLInputElement).checked)"
                  />
                </label>
              </div>
            </div>
          </div>
        </aside>
      </div>
    </Teleport>

    <!-- Quick Restore Backup Picker Modal -->
    <Teleport to="body">
      <div v-if="restoreModalOpen" class="modal-mask" @click.self="restoreModalOpen = false">
        <div class="modal-card surface-card" role="dialog" aria-label="选择要恢复的云端备份">
          <div class="modal-head">
            <h3>恢复云端备份</h3>
            <button class="icon-btn" aria-label="关闭" @click="restoreModalOpen = false">
              <X :size="18" />
            </button>
          </div>
          <div v-if="loadingBackups" class="modal-empty">正在读取云端备份列表…</div>
          <div v-else-if="availableBackups.length === 0" class="modal-empty">
            未找到云端备份包，请先前往「设置 → 同步与本地传书」配置 WebDAV 或上传本地备份 ZIP。
          </div>
          <div v-else class="restore-list">
            <button
              v-for="item in availableBackups"
              :key="`${item.source}:${item.name}`"
              class="restore-row"
              :disabled="backupBusy"
              @click="confirmRestore(item)"
            >
              <div class="restore-info">
                <span class="restore-name">{{ item.name }}</span>
                <span class="restore-src">{{ item.source === 'external' ? '外部 WebDAV' : '内置 WebDAV' }}</span>
              </div>
              <span class="restore-cta">恢复</span>
            </button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup lang="ts">
import { computed, onActivated, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  BarChart3,
  Clock,
  Cloud,
  CloudDownload,
  CloudUpload,
  RefreshCw,
  Settings,
  SlidersHorizontal,
  X,
} from 'lucide-vue-next'
import BookCover from '@/components/BookCover.vue'
import BookshelfHeaderShowcase from '@/components/BookshelfHeaderShowcase.vue'
import RecentBookStackCard from '@/components/RecentBookStackCard.vue'
import SemiCircleGoalCard from '@/components/SemiCircleGoalCard.vue'
import { api } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useReaderStore } from '@/stores/reader'
import { useToastStore } from '@/stores/toast'
import type {
  HomeDashboardPrefs,
  HomeDashboardResponse,
  HomeDashboardSectionId,
  HomeHeaderStyle,
  HomeRecentBook,
} from '@/types'

defineOptions({ name: 'HomeView' })

const router = useRouter()
const app = useAppStore()
const reader = useReaderStore()
const toast = useToastStore()

const DASHBOARD_CACHE_KEY = 'legado_home_dashboard_cache'

function readCachedDashboard(): HomeDashboardResponse | null {
  try {
    const raw = localStorage.getItem(DASHBOARD_CACHE_KEY)
    return raw ? (JSON.parse(raw) as HomeDashboardResponse) : null
  } catch {
    return null
  }
}

const initialCached = readCachedDashboard()
const dashboard = ref<HomeDashboardResponse | null>(initialCached)
let lastDashFetchAt = 0
const syncing = ref(false)
const savingGoal = ref(false)
const backupBusy = ref(false)
const showCustomize = ref(false)

const restoreModalOpen = ref(false)
const loadingBackups = ref(false)
const availableBackups = ref<{ source: 'builtin' | 'external'; name: string }[]>([])

const DEFAULT_PREFS: HomeDashboardPrefs = {
  headerStyle: 'hidden',
  visibleSections: [
    'recentBook',
    'totalReadBooks',
    'totalReadTime',
    'recentBooks',
    'dailyGoal',
    'webDavBackup',
  ],
}

const prefs = ref<HomeDashboardPrefs>(
  initialCached?.prefs ? { ...initialCached.prefs } : { ...DEFAULT_PREFS },
)

const headerStyleOptions: { id: HomeHeaderStyle; label: string }[] = [
  { id: 'hidden', label: '隐藏' },
  { id: 'diagonal', label: '倾斜封面墙' },
  { id: 'dimensional', label: '立体书架' },
]

const sectionDefinitions: { id: HomeDashboardSectionId; label: string }[] = [
  { id: 'recentBook', label: '最近阅读卡片' },
  { id: 'totalReadBooks', label: '累计阅读书籍' },
  { id: 'totalReadTime', label: '累计阅读时长' },
  { id: 'recentBooks', label: '最近打开封面栏' },
  { id: 'dailyGoal', label: '今日阅读目标' },
  { id: 'webDavBackup', label: 'WebDAV 备份卡片' },
]

const recentBooks = computed<HomeRecentBook[]>(() => dashboard.value?.recentBooks || [])

const todayMinutes = computed(() =>
  Math.floor((dashboard.value?.todayReadTimeMillis || 0) / 60_000),
)

const totalHoursText = computed(() => {
  const hours = (dashboard.value?.totalReadTimeMillis || 0) / 3_600_000
  return hours.toFixed(1)
})

const backupSubtitle = computed(() => {
  const d = dashboard.value
  if (!d) return '加载同步状态…'
  if (d.latestBackup) {
    return `最近备份：${new Date(d.latestBackup.lastModify).toLocaleString()}`
  }
  if (d.externalWebDavConfigured) {
    return d.lastSyncTime > 0
      ? `外部 WebDAV 已连接 · ${new Date(d.lastSyncTime).toLocaleTimeString()}`
      : '外部 WebDAV 已连接，可随时备份与恢复'
  }
  return '内置 WebDAV 服务已就绪（/dav/）'
})

function hasSection(id: HomeDashboardSectionId): boolean {
  return prefs.value.visibleSections.includes(id)
}

async function loadDashboard(force = false) {
  if (!force && dashboard.value && Date.now() - lastDashFetchAt < 30_000) return
  try {
    const res = await api.getHomeDashboard()
    if (res.isSuccess && res.data) {
      dashboard.value = res.data
      lastDashFetchAt = Date.now()
      try {
        localStorage.setItem(DASHBOARD_CACHE_KEY, JSON.stringify(res.data))
      } catch {
        // ignore
      }
      if (res.data.prefs) {
        prefs.value = res.data.prefs
      }
      const firstCover = res.data.recentBooks[0]?.coverUrl
      if (firstCover) app.applyCoverMonet(firstCover)
    }
  } catch {
    // 401 handled globally
  }
}

async function persistPrefs(next: HomeDashboardPrefs) {
  prefs.value = next
  try {
    await api.saveHomePrefs(next)
  } catch {
    toast.error('保存首页配置失败')
  }
}

function setHeaderStyle(style: HomeHeaderStyle) {
  persistPrefs({ ...prefs.value, headerStyle: style })
}

function toggleSection(id: HomeDashboardSectionId, visible: boolean) {
  const nextList = visible
    ? Array.from(new Set([...prefs.value.visibleSections, id]))
    : prefs.value.visibleSections.filter(s => s !== id)
  persistPrefs({ ...prefs.value, visibleSections: nextList })
}

function openBook(b: HomeRecentBook) {
  const full = reader.shelf.find(s => s.bookUrl === b.bookUrl)
  if (full) reader.currentBook = full
  router.push({ path: '/read', query: { url: b.bookUrl } })
}

async function quickSync() {
  syncing.value = true
  try {
    const res = await api.pullProgress(true)
    if (res.isSuccess) {
      toast.show(res.data?.message || '同步完成')
      await Promise.all([loadDashboard(true), reader.loadShelf(app.shelfSort, true)])
    } else {
      toast.error(res.errorMsg || '同步失败')
    }
  } finally {
    syncing.value = false
  }
}

async function onUpdateGoal(minutes: number) {
  savingGoal.value = true
  try {
    const res = await api.updateReadingGoal(minutes)
    if (res.isSuccess && dashboard.value) {
      dashboard.value.dailyGoalMinutes = res.data.dailyGoalMinutes
      toast.show(`每日阅读目标已设为 ${res.data.dailyGoalMinutes} 分钟`)
    }
  } finally {
    savingGoal.value = false
  }
}

async function quickBackup() {
  backupBusy.value = true
  try {
    const target = dashboard.value?.externalWebDavConfigured ? 'external' : 'builtin'
    const res = await api.exportBackup(target)
    if (res.isSuccess) {
      toast.show(`备份成功：${res.data?.fileName}`)
      await loadDashboard(true)
    } else {
      toast.error(res.errorMsg || '备份失败')
    }
  } finally {
    backupBusy.value = false
  }
}

async function openRestorePicker() {
  restoreModalOpen.value = true
  loadingBackups.value = true
  availableBackups.value = []
  try {
    const [statusRes, extRes] = await Promise.all([
      api.getSyncStatus().catch(() => null),
      api.listExternalBackups().catch(() => null),
    ])
    const list: { source: 'builtin' | 'external'; name: string }[] = []
    if (extRes?.isSuccess && Array.isArray(extRes.data)) {
      extRes.data.forEach(name => list.push({ source: 'external', name }))
    }
    if (statusRes?.isSuccess && statusRes.data?.builtInBackups) {
      statusRes.data.builtInBackups.forEach(b =>
        list.push({ source: 'builtin', name: b.relativePath }),
      )
    }
    availableBackups.value = list
  } finally {
    loadingBackups.value = false
  }
}

async function confirmRestore(item: { source: 'builtin' | 'external'; name: string }) {
  if (!window.confirm(`确定从「${item.name}」恢复书架与规则吗？（不会覆盖网页端更新的阅读进度）`)) {
    return
  }
  backupBusy.value = true
  try {
    const res = await api.importBackup(item.source, item.name)
    if (res.isSuccess && res.data) {
      toast.show(`恢复完成：新增 ${res.data.booksImported} 本，更新 ${res.data.booksUpdated} 本`)
      restoreModalOpen.value = false
      await Promise.all([loadDashboard(true), reader.loadShelf(app.shelfSort, true)])
    } else {
      toast.error(res.errorMsg || '恢复失败')
    }
  } finally {
    backupBusy.value = false
  }
}

onMounted(() => loadDashboard(true))
onActivated(() => loadDashboard(false))
</script>

<style scoped>
.home-page {
  max-width: 1120px;
  margin: 0 auto;
  padding: 20px 26px 56px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.home-top {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
}

.home-title {
  margin: 0;
  font-size: 28px;
  font-weight: 700;
  letter-spacing: -0.01em;
}

.home-sub {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--md-on-surface-variant);
}

.home-top-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.dashboard-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(0, 0.95fr);
  gap: 14px;
  align-items: start;
}

.dash-col {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
}

/* Dual Statistic Cards */
.stats-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.stat-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 13px 16px;
  border-radius: 20px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  text-align: left;
  transition: border-color 160ms var(--ease-standard), transform 140ms var(--ease-standard);
}

.stat-card:hover {
  border-color: var(--md-primary);
  transform: translateY(-1px);
}

.stat-ico {
  color: var(--md-primary);
  flex-shrink: 0;
}

.stat-body {
  min-width: 0;
}

.stat-label {
  font-size: 12px;
  color: var(--md-on-surface-variant);
}

.stat-val-row {
  display: flex;
  align-items: baseline;
  gap: 4px;
  margin-top: 2px;
}

.stat-val {
  font-size: 21px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.stat-unit {
  font-size: 12px;
  color: var(--md-on-surface-variant);
}

/* Recent Horizontal Cover Strip */
.recent-strip-card {
  border-radius: 22px;
  background: var(--md-surface-container-low);
  border: 1px solid var(--md-outline-variant);
  padding: 14px 16px 16px;
}

.strip-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13.5px;
  font-weight: 600;
  margin-bottom: 11px;
}

.strip-all {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--md-primary);
  text-decoration: none;
}

.strip-scroll {
  display: flex;
  gap: 11px;
  overflow-x: auto;
  padding-bottom: 4px;
  scrollbar-width: thin;
}

.strip-book {
  width: 68px;
  flex-shrink: 0;
  padding: 0;
  border: none;
  background: transparent;
  display: flex;
  flex-direction: column;
  gap: 5px;
  text-align: left;
}

.strip-cover {
  width: 68px;
  transition: transform 160ms var(--ease-standard);
}

.strip-book:hover .strip-cover {
  transform: translateY(-2px);
}

.strip-name {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* WebDAV Backup Card */
.backup-card {
  border-radius: 22px;
  background: var(--md-surface-container-low);
  border: 1px solid var(--md-outline-variant);
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.backup-head {
  display: flex;
  align-items: flex-start;
  gap: 11px;
}

.backup-ico {
  color: var(--md-primary);
  margin-top: 2px;
  flex-shrink: 0;
}

.muted-ico {
  color: var(--md-on-surface-variant);
}

.backup-meta {
  flex: 1;
  min-width: 0;
}

.backup-meta h2 {
  margin: 0 0 3px;
  font-size: 16px;
  font-weight: 600;
}

.backup-meta p {
  margin: 0;
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
  line-height: 1.45;
}

.backup-actions {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.tonal-action {
  height: 38px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 500;
  transition: background-color 150ms, border-color 150ms, color 150ms;
}

.tonal-action:hover:not(:disabled) {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  border-color: var(--md-primary);
}

.tonal-action:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

/* Customize Drawer */
.drawer-mask,
.modal-mask {
  position: fixed;
  inset: 0;
  z-index: 1200;
  background: rgba(0, 0, 0, 0.42);
  backdrop-filter: blur(4px);
  display: flex;
}

.drawer-mask {
  justify-content: flex-end;
}

.modal-mask {
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.custom-drawer {
  width: min(360px, 90vw);
  height: 100%;
  border-radius: 20px 0 0 20px;
  display: flex;
  flex-direction: column;
}

.drawer-head,
.modal-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 14px 12px 20px;
  border-bottom: 1px solid var(--md-outline-variant);
}

.drawer-head h3,
.modal-head h3 {
  margin: 0;
  font-size: 17px;
}

.drawer-body {
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 22px;
  overflow-y: auto;
}

.pref-group {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.pref-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--md-on-surface-variant);
}

.style-seg {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  padding: 4px;
  border-radius: 14px;
  background: var(--md-surface-container-low);
}

.style-seg button {
  height: 34px;
  border: none;
  border-radius: 10px;
  background: transparent;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
}

.style-seg button.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.toggle-list {
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.toggle-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 14px;
  cursor: pointer;
}

.toggle-item input {
  width: 18px;
  height: 18px;
  accent-color: var(--md-primary);
}

/* Restore Modal */
.modal-card {
  width: min(440px, 100%);
  max-height: 75vh;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.modal-empty {
  padding: 30px 20px;
  text-align: center;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
}

.restore-list {
  padding: 12px 16px 18px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.restore-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 11px 14px;
  border-radius: 14px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  text-align: left;
}

.restore-row:hover:not(:disabled) {
  border-color: var(--md-primary);
  background: var(--md-primary-container);
}

.restore-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.restore-name {
  font-size: 13.5px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.restore-src {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
}

.restore-cta {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--md-primary);
  flex-shrink: 0;
}

.spin {
  animation: spin 0.9s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 860px) {
  .dashboard-grid {
    grid-template-columns: 1fr;
  }
  .home-page {
    padding: 14px 16px 32px;
  }
}
</style>
