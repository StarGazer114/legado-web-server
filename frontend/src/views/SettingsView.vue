<template>
  <div class="settings-page">
    <header class="settings-head">
      <h1>设置</h1>
      <p class="subtitle">管理云端同步、书源、替换净化规则、主题外观与服务器安全</p>
    </header>

    <!-- Group 1: Sync & Transfer -->
    <section class="spliced-section">
      <div class="group-title">数据与同步</div>
      <div class="spliced-group">
        <router-link to="/settings/sync" class="spliced-item">
          <div class="item-icon-box">
            <Cloud :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">同步与本地传书</div>
            <div class="item-desc">{{ syncSummary }}</div>
          </div>
          <ChevronRight :size="18" class="item-arrow" />
        </router-link>

        <label class="spliced-item interactive" :class="{ disabled: savingSyncToggle }">
          <div class="item-icon-box">
            <FolderSync :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">自动拉取外部 WebDAV 备份同步书架</div>
            <div class="item-desc">
              <template v-if="extWebDavConfigured">
                定时与手动同步时自动检测手机最新备份包并无损合并新书，不回滚进度与封面
                <template v-if="lastAutoBackupName"> · 最近：{{ lastAutoBackupName }}</template>
              </template>
              <template v-else>
                在「同步与本地传书」配置坚果云等外部 WebDAV 后生效
              </template>
            </div>
          </div>
          <input
            v-model="autoSyncBackup"
            type="checkbox"
            class="md-switch"
            :disabled="savingSyncToggle"
            @change="saveSyncToggles"
          />
        </label>

        <label class="spliced-item interactive" :class="{ disabled: savingSyncToggle }">
          <div class="item-icon-box">
            <Clock :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">同步阅读时长统计（readRecord）</div>
            <div class="item-desc">
              恢复或自动拉取备份包时幂等合并手机端累计阅读时长与今日时长，网页备份时一并导出
            </div>
          </div>
          <input
            v-model="autoSyncReadRecord"
            type="checkbox"
            class="md-switch"
            :disabled="savingSyncToggle"
            @change="saveSyncToggles"
          />
        </label>

        <label class="spliced-item interactive" :class="{ disabled: savingCacheToggle }">
          <div class="item-icon-box">
            <Download :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">添加在线书籍自动后台缓存全文</div>
            <div class="item-desc">
              通过搜索、发现页或 WebDAV 同步新增在线书后，服务器自动在后台抓取全部章节落盘，浏览器阅读时直接读取服务端缓存
            </div>
          </div>
          <input
            v-model="autoCacheOnAdd"
            type="checkbox"
            class="md-switch"
            :disabled="savingCacheToggle"
            @change="saveBookCacheToggle"
          />
        </label>

        <button
          class="spliced-item interactive"
          :disabled="triggeringCacheAll || serverCacheTotalBooks === 0"
          @click="toggleCacheAllOnlineBooks"
        >
          <div class="item-icon-box">
            <Server :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">服务端在线书籍缓存</div>
            <div class="item-desc">
              <template v-if="serverCacheStatus">
                共 {{ serverCacheStatus.summary.totalBooks }} 本在线书 · 已缓存
                {{ serverCacheStatus.summary.totalCachedChapters }}/{{ serverCacheStatus.summary.totalChapters }} 章（约
                {{ formatCacheBytes(serverCacheStatus.summary.totalCacheBytes) }}）
                <template v-if="serverCacheStatus.summary.activeCount > 0">
                  · 正在后台缓存 {{ serverCacheStatus.summary.activeCount }} 本
                </template>
              </template>
              <template v-else>
                查看并一键触发所有在线书的服务端全本缓存
              </template>
            </div>
          </div>
          <span class="count-pill">
            <template v-if="triggeringCacheAll">处理中…</template>
            <template v-else-if="serverCacheStatus && serverCacheStatus.summary.activeCount > 0">停止缓存</template>
            <template v-else>缓存全部</template>
          </span>
        </button>

        <label class="spliced-item interactive">
          <div class="item-icon-box">
            <HardDrive :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">浏览器本地保留书籍缓存（IndexedDB）</div>
            <div class="item-desc">
              在当前浏览器持久化保存目录与章节正文，翻页、刷新及弱网/断网时零等待直接从本机读取
            </div>
          </div>
          <input
            :checked="localCache.prefs.enabled"
            type="checkbox"
            class="md-switch"
            @change="onToggleBrowserCacheEnabled(($event.target as HTMLInputElement).checked)"
          />
        </label>

        <label
          class="spliced-item interactive"
          :class="{ disabled: !localCache.prefs.enabled }"
        >
          <div class="item-icon-box">
            <Laptop :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">打开书籍时自动同步服务端缓存到本机</div>
            <div class="item-desc">
              进入阅读页后，后台按当前章节优先把服务端已缓存的全文分片拉取到浏览器本地，自动支持离线畅读
            </div>
          </div>
          <input
            :checked="localCache.prefs.autoSyncCurrentBook"
            type="checkbox"
            class="md-switch"
            :disabled="!localCache.prefs.enabled"
            @change="onToggleAutoSyncCurrentBook(($event.target as HTMLInputElement).checked)"
          />
        </label>

        <div class="spliced-item static-item">
          <div class="item-icon-box">
            <BookMarked :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">浏览器本机书籍缓存</div>
            <div class="item-desc">
              <template v-if="localCache.totalBookCount > 0">
                已在本机保存 {{ localCache.totalBookCount }} 本书 · 共
                {{ localCache.totalChapterCount }} 章（约
                {{ formatCacheBytes(localCache.totalBytes) }}）
              </template>
              <template v-else>
                当前浏览器尚未保存离线书籍章节
              </template>
              <template v-if="localCache.activeSyncCount > 0">
                · 正在同步 {{ localCache.activeSyncCount }} 本
              </template>
            </div>
          </div>
          <div class="inline-pill-actions">
            <button
              class="count-pill action-pill"
              :disabled="syncingAllToBrowser && localCache.activeSyncCount === 0"
              @click="toggleSyncAllToBrowser"
            >
              {{ localCache.activeSyncCount > 0 ? '停止同步' : '同步到本机' }}
            </button>
            <button
              v-if="localCache.totalChapterCount > 0 && localCache.activeSyncCount === 0"
              class="count-pill action-pill danger-pill"
              :disabled="clearingBookCache"
              @click="clearBrowserBookCaches"
            >
              {{ clearingBookCache ? '清理中…' : '清空章节' }}
            </button>
          </div>
        </div>
      </div>
    </section>

    <!-- Group 2: Rules (Book Sources & Replace Rules) -->
    <section class="spliced-section">
      <div class="group-title">规则管理</div>
      <div class="spliced-group">
        <router-link to="/settings/sources" class="spliced-item">
          <div class="item-icon-box">
            <Code2 :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">书源与订阅源管理</div>
            <div class="item-desc">导入导出 JSON、在线编辑与同端口 WebSocket 实时调试</div>
          </div>
          <span v-if="dashboard" class="count-pill">
            {{ dashboard.bookSourceCount }} 书源
          </span>
          <ChevronRight :size="18" class="item-arrow" />
        </router-link>

        <router-link to="/settings/replace" class="spliced-item">
          <div class="item-icon-box">
            <Sparkles :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">替换净化规则</div>
            <div class="item-desc">正则 / 文本净化广告与错别字，支持实时测试</div>
          </div>
          <span v-if="dashboard" class="count-pill">
            {{ dashboard.enabledReplaceRuleCount }}/{{ dashboard.replaceRuleCount }} 启用
          </span>
          <ChevronRight :size="18" class="item-arrow" />
        </router-link>
      </div>
    </section>

    <!-- Group 3: Appearance & Fonts -->
    <section class="spliced-section">
      <div class="group-title">外观与字体</div>
      <div class="spliced-group">
        <label class="spliced-item interactive">
          <div class="item-icon-box">
            <Moon v-if="app.darkMode" :size="20" />
            <Sun v-else :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">深色外观</div>
            <div class="item-desc">切换首页、书架与设置界面的昼夜配色</div>
          </div>
          <input v-model="app.darkMode" type="checkbox" class="md-switch" />
        </label>

        <label class="spliced-item interactive">
          <div class="item-icon-box">
            <Palette :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">封面莫奈动态取色（Monet）</div>
            <div class="item-desc">根据最近阅读书籍的封面自动提取主题强调色</div>
          </div>
          <input v-model="app.monetCoverEnabled" type="checkbox" class="md-switch" />
        </label>

        <div class="spliced-item static-item">
          <div class="item-icon-box">
            <SwatchBook :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">MD3 主题色调</div>
            <div class="seed-row">
              <button
                v-for="preset in MD3_SEED_PRESETS"
                :key="preset.hex"
                class="seed-dot"
                :class="{ active: app.seedHex === preset.hex }"
                :style="{ background: preset.hex }"
                :title="preset.name"
                @click="app.seedHex = preset.hex"
              />
            </div>
          </div>
        </div>

        <div class="spliced-item static-item">
          <div class="item-icon-box">
            <Type :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">阅读字体库</div>
            <div class="item-desc">
              已内置自托管「霞鹜文楷屏幕版」（浏览器长效缓存）；自定义目录 <code>/data/fonts/</code> 已识别
              {{ reader.customFonts.length }} 个字体
            </div>
          </div>
        </div>

        <button class="spliced-item interactive" :disabled="clearingCache" @click="clearCache">
          <div class="item-icon-box">
            <HardDrive :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">浏览器封面与字体缓存</div>
            <div class="item-desc">
              已本地持久化 {{ cacheStats.coverCount }} 张封面、{{ cacheStats.fontCount }} 个字体（约
              {{ formatCacheBytes(cacheStats.totalBytes) }}），切页与刷新零重复加载（不影响已离线的书籍章节）
            </div>
          </div>
          <span class="count-pill">{{ clearingCache ? '清理中…' : '清理缓存' }}</span>
        </button>
      </div>
    </section>

    <!-- Group 4: Account & Security -->
    <section class="spliced-section">
      <div class="group-title">账户与安全</div>
      <div class="spliced-group">
        <button
          class="spliced-item interactive"
          :disabled="!auth.authEnabled"
          @click="openPasswordModal"
        >
          <div class="item-icon-box">
            <KeyRound :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">修改管理密码</div>
            <div class="item-desc">
              <template v-if="auth.authEnabled">
                当前账号：<strong>{{ auth.username || 'admin' }}</strong>
                · 修改后同步作用于网页登录与内置 WebDAV（<code>/dav/</code>），重启容器持久化保留
              </template>
              <template v-else>
                当前服务端未启用鉴权（AUTH_ENABLED=false）
              </template>
            </div>
          </div>
          <span v-if="auth.hasCustomPassword" class="count-pill">已自定义</span>
          <ChevronRight :size="18" class="item-arrow" />
        </button>

        <button
          v-if="auth.authEnabled && auth.authenticated"
          class="spliced-item interactive danger-item"
          @click="handleLogout"
        >
          <div class="item-icon-box danger">
            <LogOut :size="20" />
          </div>
          <div class="item-body">
            <div class="item-title">退出登录</div>
            <div class="item-desc">清除当前浏览器的登录会话 Cookie</div>
          </div>
        </button>
      </div>
    </section>

    <!-- Change Admin Password Modal -->
    <Teleport to="body">
      <div v-if="pwdModalOpen" class="modal-mask" @click.self="closePasswordModal">
        <div class="modal-card surface-card" role="dialog" aria-label="修改管理密码">
          <div class="modal-head">
            <h3>修改管理密码</h3>
            <button class="icon-btn" aria-label="关闭" @click="closePasswordModal">
              <X :size="18" />
            </button>
          </div>

          <form class="pwd-form" @submit.prevent="submitPasswordChange">
            <p class="pwd-note">
              新密码将以 PBKDF2 加盐哈希持久化保存，修改后其他设备的旧登录态会立即失效，手机端如连接了内置 WebDAV 也请同步更新密码。
            </p>

            <label class="fld">
              <span>管理账号</span>
              <input
                v-model="pwdForm.newUsername"
                class="field-input"
                autocomplete="username"
                placeholder="留空保持当前账号不变"
              />
            </label>

            <label class="fld">
              <span>当前密码</span>
              <input
                v-model="pwdForm.currentPassword"
                class="field-input"
                type="password"
                autocomplete="current-password"
                required
                placeholder="请输入当前管理密码"
              />
            </label>

            <label class="fld">
              <span>新密码（至少 6 位）</span>
              <input
                v-model="pwdForm.newPassword"
                class="field-input"
                type="password"
                autocomplete="new-password"
                minlength="6"
                required
                placeholder="建议 8 位以上字母与数字组合"
              />
              <div v-if="pwdForm.newPassword" class="strength-bar">
                <div class="strength-track">
                  <div
                    class="strength-fill"
                    :class="strengthInfo.level"
                    :style="{ width: strengthInfo.width }"
                  />
                </div>
                <span class="strength-text">{{ strengthInfo.label }}</span>
              </div>
            </label>

            <label class="fld">
              <span>确认新密码</span>
              <input
                v-model="pwdForm.confirmPassword"
                class="field-input"
                type="password"
                autocomplete="new-password"
                required
                placeholder="请再次输入新密码"
              />
            </label>

            <div v-if="pwdError" class="err-banner">{{ pwdError }}</div>

            <div class="modal-foot">
              <button type="button" class="btn btn-outlined" @click="closePasswordModal">
                取消
              </button>
              <button type="submit" class="btn btn-primary" :disabled="submittingPwd">
                {{ submittingPwd ? '保存中…' : '确认修改' }}
              </button>
            </div>
          </form>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup lang="ts">
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue'
import {
  BookMarked,
  ChevronRight,
  Clock,
  Cloud,
  Code2,
  Download,
  FolderSync,
  HardDrive,
  KeyRound,
  Laptop,
  LogOut,
  Moon,
  Palette,
  Server,
  Sparkles,
  Sun,
  SwatchBook,
  Type,
  X,
} from 'lucide-vue-next'
import { api } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import { useLocalCacheStore } from '@/stores/localCache'
import { useReaderStore } from '@/stores/reader'
import { useToastStore } from '@/stores/toast'
import type { BookCacheStatusResponse, HomeDashboardResponse } from '@/types'
import { clearLocalAssetCache, getLocalCacheStats, type LocalCacheStats } from '@/utils/assetCache'
import { MD3_SEED_PRESETS } from '@/utils/monetColor'

defineOptions({ name: 'SettingsView' })

const app = useAppStore()
const auth = useAuthStore()
const localCache = useLocalCacheStore()
const reader = useReaderStore()
const toast = useToastStore()

const dashboard = ref<HomeDashboardResponse | null>(null)
const cacheStats = ref<LocalCacheStats>({ coverCount: 0, fontCount: 0, totalBytes: 0 })
const clearingCache = ref(false)
const clearingBookCache = ref(false)
const syncingAllToBrowser = ref(false)
const autoSyncBackup = ref(true)
const autoSyncReadRecord = ref(true)
const extWebDavConfigured = ref(false)
const lastAutoBackupName = ref('')
const savingSyncToggle = ref(false)
const autoCacheOnAdd = ref(true)
const savingCacheToggle = ref(false)
const triggeringCacheAll = ref(false)
const serverCacheStatus = ref<BookCacheStatusResponse | null>(null)
const serverCacheTotalBooks = computed(() => serverCacheStatus.value?.summary.totalBooks ?? 0)
let serverCachePollTimer: number | null = null
const pwdModalOpen = ref(false)
const submittingPwd = ref(false)
const pwdError = ref('')

const pwdForm = reactive({
  newUsername: '',
  currentPassword: '',
  newPassword: '',
  confirmPassword: '',
})

const syncSummary = computed(() => {
  const d = dashboard.value
  if (!d) return '内置 WebDAV、坚果云/外部网盘同步、备份恢复与本地上传'
  if (d.externalWebDavConfigured) {
    return d.lastSyncMessage && d.lastSyncMessage !== '尚未同步'
      ? `外部 WebDAV 已启用 · ${d.lastSyncMessage}`
      : '外部 WebDAV 已配置 · 内置 WebDAV (/dav/) 就绪'
  }
  return '内置 WebDAV (/dav/) 已启用 · 可配置外部网盘或上传本地电子书'
})

const strengthInfo = computed(() => {
  const p = pwdForm.newPassword
  let score = 0
  if (p.length >= 6) score++
  if (p.length >= 10) score++
  if (/[a-z]/.test(p) && /[A-Z]/.test(p)) score++
  if (/\d/.test(p)) score++
  if (/[^a-zA-Z0-9]/.test(p)) score++

  if (p.length < 6 || score <= 1) return { level: 'weak', width: '28%', label: '较弱' }
  if (score <= 3) return { level: 'mid', width: '64%', label: '中等' }
  return { level: 'strong', width: '100%', label: '强' }
})

function stopServerCachePoll() {
  if (serverCachePollTimer !== null) {
    window.clearTimeout(serverCachePollTimer)
    serverCachePollTimer = null
  }
}

async function refreshServerCacheStatus() {
  stopServerCachePoll()
  try {
    const res = await api.getBookCacheStatus()
    if (res.isSuccess && res.data) {
      serverCacheStatus.value = res.data
      autoCacheOnAdd.value = res.data.autoCacheOnAdd
      if (res.data.summary.activeCount > 0) {
        serverCachePollTimer = window.setTimeout(refreshServerCacheStatus, 2500)
      }
    }
  } catch {
    // ignore
  }
}

async function loadMeta() {
  try {
    const [res, syncRes, stats] = await Promise.all([
      api.getHomeDashboard().catch(() => null),
      api.getSyncStatus().catch(() => null),
      getLocalCacheStats(),
    ])
    if (res?.isSuccess) dashboard.value = res.data
    if (syncRes?.isSuccess && syncRes.data) {
      app.syncStatus = syncRes.data
      const ext = syncRes.data.externalWebDav
      extWebDavConfigured.value = Boolean(ext?.configured)
      autoSyncBackup.value = ext?.autoSyncBackup ?? true
      autoSyncReadRecord.value = ext?.autoSyncReadRecord ?? true
      lastAutoBackupName.value = ext?.lastAutoBackupName || ''
    }
    cacheStats.value = stats
    void localCache.init()
    refreshServerCacheStatus()
  } catch {
    // ignore if unauth
  }
}

function onToggleBrowserCacheEnabled(val: boolean) {
  localCache.updatePrefs({ enabled: val })
  toast.show(val ? '已开启浏览器本地书籍缓存（IndexedDB）' : '已关闭浏览器本地书籍缓存')
}

function onToggleAutoSyncCurrentBook(val: boolean) {
  localCache.updatePrefs({ autoSyncCurrentBook: val })
  toast.show(val ? '已开启打开书籍时自动同步服务端缓存到本机' : '已关闭自动同步，仍可手动存到本机')
}

async function toggleSyncAllToBrowser() {
  if (localCache.activeSyncCount > 0) {
    localCache.cancelAllSyncs()
    toast.show('已停止所有浏览器本地缓存同步')
    return
  }
  syncingAllToBrowser.value = true
  try {
    if (reader.shelf.length === 0) {
      await reader.loadShelf(app.shelfSort, true)
    }
    const statusRes = await api.getBookCacheStatus().catch(() => null)
    const taskMap: Record<string, any> = {}
    if (statusRes?.isSuccess && statusRes.data) {
      serverCacheStatus.value = statusRes.data
      for (const t of statusRes.data.tasks) taskMap[t.bookUrl] = t
    }
    const res = await localCache.syncAllServerCachedBooks(reader.shelf, taskMap)
    if (res.booksSynced === 0) {
      toast.show('所有服务端已缓存书籍均已保存在当前浏览器本地')
    } else {
      toast.show(`已同步 ${res.booksSynced} 本书到浏览器本地（新增 ${res.chaptersAdded} 章）`)
    }
  } catch {
    toast.error('同步到浏览器本地失败')
  } finally {
    syncingAllToBrowser.value = false
  }
}

async function clearBrowserBookCaches() {
  if (!window.confirm('确定清空当前浏览器本地保存的所有离线书籍目录与章节正文吗？（不影响服务器上的缓存）')) return
  clearingBookCache.value = true
  try {
    await localCache.clearAllBooks()
    toast.show('已清空浏览器本地书籍章节缓存')
  } finally {
    clearingBookCache.value = false
  }
}

async function saveBookCacheToggle() {
  savingCacheToggle.value = true
  try {
    const res = await api.saveBookCacheConfig({ autoCacheOnAdd: autoCacheOnAdd.value })
    if (res.isSuccess) {
      toast.show(autoCacheOnAdd.value ? '已开启添加在线书自动后台缓存' : '已关闭自动后台缓存')
    } else {
      toast.error(res.errorMsg || '保存缓存设置失败')
    }
  } catch {
    toast.error('保存缓存设置失败')
  } finally {
    savingCacheToggle.value = false
  }
}

async function toggleCacheAllOnlineBooks() {
  triggeringCacheAll.value = true
  try {
    if ((serverCacheStatus.value?.summary.activeCount ?? 0) > 0) {
      const res = await api.cancelBookCache()
      if (res.isSuccess) {
        toast.show('已停止所有后台缓存任务')
      }
    } else {
      const res = await api.startBookCache()
      if (res.isSuccess) {
        toast.show(`已加入队列，正在后台缓存 ${res.data?.started ?? 0} 本在线书籍`)
      } else {
        toast.error(res.errorMsg || '启动全本缓存失败')
      }
    }
    await refreshServerCacheStatus()
  } catch {
    toast.error('操作服务端缓存失败')
  } finally {
    triggeringCacheAll.value = false
  }
}

async function saveSyncToggles() {
  savingSyncToggle.value = true
  try {
    const res = await api.saveExternalWebDav({
      autoSyncBackup: autoSyncBackup.value,
      autoSyncReadRecord: autoSyncReadRecord.value,
    })
    if (res.isSuccess) {
      toast.show('同步开关设置已保存')
      await app.loadSyncStatus()
    } else {
      toast.error(res.errorMsg || '保存同步设置失败')
    }
  } catch {
    toast.error('保存同步设置失败')
  } finally {
    savingSyncToggle.value = false
  }
}

function formatCacheBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

async function clearCache() {
  if (!window.confirm('确定清空本地缓存的封面、字体与列表快照吗？下次打开会重新从服务器拉取。')) return
  clearingCache.value = true
  try {
    await clearLocalAssetCache()
    cacheStats.value = await getLocalCacheStats()
    toast.show('本地浏览器缓存已清空')
  } finally {
    clearingCache.value = false
  }
}

function openPasswordModal() {
  pwdForm.newUsername = auth.username || 'admin'
  pwdForm.currentPassword = ''
  pwdForm.newPassword = ''
  pwdForm.confirmPassword = ''
  pwdError.value = ''
  pwdModalOpen.value = true
}

function closePasswordModal() {
  pwdModalOpen.value = false
  pwdError.value = ''
}

async function submitPasswordChange() {
  pwdError.value = ''
  if (pwdForm.newPassword.length < 6) {
    pwdError.value = '新密码长度至少为 6 位'
    return
  }
  if (pwdForm.newPassword !== pwdForm.confirmPassword) {
    pwdError.value = '两次输入的新密码不一致'
    return
  }
  submittingPwd.value = true
  try {
    const err = await auth.changePassword(
      pwdForm.currentPassword,
      pwdForm.newPassword,
      pwdForm.newUsername,
    )
    if (err) {
      pwdError.value = err
    } else {
      toast.show('管理密码已更新并生效')
      closePasswordModal()
    }
  } finally {
    submittingPwd.value = false
  }
}

async function handleLogout() {
  if (!window.confirm('确定要退出当前登录会话吗？')) return
  await auth.logout()
}

onMounted(loadMeta)
onActivated(loadMeta)
onDeactivated(stopServerCachePoll)
onBeforeUnmount(stopServerCachePoll)
</script>

<style scoped>
.settings-page {
  max-width: 820px;
  margin: 0 auto;
  padding: 20px 26px 64px;
  display: flex;
  flex-direction: column;
  gap: 22px;
}

.settings-head h1 {
  margin: 0;
  font-size: 28px;
  font-weight: 700;
}

.subtitle {
  margin: 5px 0 0;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
}

/* legado-with-MD3 SplicedColumnGroup styling */
.spliced-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.group-title {
  padding: 0 12px;
  font-size: 13px;
  font-weight: 600;
  color: var(--md-primary);
}

.spliced-group {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.spliced-item {
  display: flex;
  align-items: center;
  gap: 14px;
  width: 100%;
  padding: 15px 18px;
  border: none;
  background: var(--md-surface-container-low);
  color: var(--md-on-surface);
  text-decoration: none;
  text-align: left;
  border-radius: 5px;
  transition: background-color 150ms var(--ease-standard);
}

.spliced-item:first-child {
  border-top-left-radius: 20px;
  border-top-right-radius: 20px;
}

.spliced-item:last-child {
  border-bottom-left-radius: 20px;
  border-bottom-right-radius: 20px;
}

.spliced-item:not(.static-item):not(:disabled):hover {
  background: var(--md-surface-container);
}

.spliced-item:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.spliced-item.interactive {
  cursor: pointer;
}

.item-icon-box {
  width: 40px;
  height: 40px;
  border-radius: 13px;
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.item-icon-box.danger {
  background: var(--md-danger-bg);
  color: var(--md-danger);
}

.item-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.item-title {
  font-size: 15px;
  font-weight: 600;
}

.item-desc {
  font-size: 12.5px;
  line-height: 1.5;
  color: var(--md-on-surface-variant);
}

.item-desc code {
  font-family: var(--font-mono);
  font-size: 11.5px;
  padding: 1px 5px;
  border-radius: 5px;
  background: var(--md-surface-container);
}

.count-pill {
  padding: 3px 10px;
  border-radius: var(--radius-pill);
  background: var(--md-surface-elevated);
  border: 1px solid var(--md-outline-variant);
  font-size: 12px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
  flex-shrink: 0;
}

.inline-pill-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.action-pill {
  cursor: pointer;
  transition: background-color 140ms, border-color 140ms, color 140ms;
}

.action-pill:hover:not(:disabled) {
  border-color: var(--md-primary);
  color: var(--md-primary);
}

.action-pill.danger-pill:hover:not(:disabled) {
  border-color: var(--md-danger);
  color: var(--md-danger);
}

.item-arrow {
  color: var(--md-on-surface-variant);
  flex-shrink: 0;
}

.danger-item .item-title {
  color: var(--md-danger);
}

.md-switch {
  width: 20px;
  height: 20px;
  accent-color: var(--md-primary);
  cursor: pointer;
}

.seed-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 6px;
  flex-wrap: wrap;
}

.seed-dot {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: 2.5px solid transparent;
  transition: transform 140ms;
}

.seed-dot.active {
  border-color: var(--md-on-surface);
  transform: scale(1.12);
}

/* Password Modal */
.modal-mask {
  position: fixed;
  inset: 0;
  z-index: 1200;
  background: rgba(0, 0, 0, 0.44);
  backdrop-filter: blur(4px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.modal-card {
  width: min(440px, 100%);
  overflow: hidden;
}

.modal-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 14px 12px 22px;
  border-bottom: 1px solid var(--md-outline-variant);
}

.modal-head h3 {
  margin: 0;
  font-size: 18px;
}

.pwd-form {
  padding: 18px 22px 22px;
  display: flex;
  flex-direction: column;
  gap: 13px;
}

.pwd-note {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--md-on-surface-variant);
}

.fld {
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
}

.strength-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 3px;
}

.strength-track {
  flex: 1;
  height: 4px;
  border-radius: 999px;
  background: var(--md-surface-container-high);
  overflow: hidden;
}

.strength-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 200ms;
}
.strength-fill.weak {
  background: var(--md-danger);
}
.strength-fill.mid {
  background: #d9822b;
}
.strength-fill.strong {
  background: var(--md-primary);
}

.strength-text {
  font-size: 11.5px;
}

.err-banner {
  padding: 9px 12px;
  border-radius: 10px;
  background: var(--md-danger-bg);
  color: var(--md-danger);
  font-size: 13px;
}

.modal-foot {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 4px;
}

@media (max-width: 768px) {
  .settings-page {
    padding: 14px 16px 36px;
  }
}
</style>
