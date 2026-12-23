<template>
  <div class="sync-page">
    <SubPageHeader title="同步与本地传书" />
    <header class="page-head">
      <div>
        <h1>同步中心 & 本地传书</h1>
        <p class="subtitle">
          与 Android 原版 Legado / Legado-MD3 无缝双向同步阅读进度、书架、书源与本地电子书
        </p>
      </div>
      <div class="head-btns">
        <button class="btn btn-primary" :disabled="pulling" @click="pullProgress">
          <Download :size="16" :class="{ spin: pulling }" />
          <span>立即拉取进度</span>
        </button>
        <button class="btn btn-tonal" :disabled="pushing" @click="pushProgress">
          <Upload :size="16" :class="{ spin: pushing }" />
          <span>推送进度到云端</span>
        </button>
      </div>
    </header>

    <div class="sync-grid">
      <!-- Card 1: Built-in WebDAV Server (Mode A - Recommended) -->
      <section class="card surface-card">
        <div class="card-head">
          <div class="card-title-row">
            <Server :size="20" class="accent-ico" />
            <h2>模式 A：内置 WebDAV 服务端</h2>
            <span class="badge primary">推荐 · 零第三方依赖</span>
          </div>
          <p class="card-desc">
            在手机端 Legado / Legado-MD3「我的 → 备份与恢复 → WebDAV 设置」中填入下方参数，App 与网页端将共用同一份实时进度与备份。
          </p>
        </div>

        <div class="kv-box">
          <div class="kv-row">
            <span class="kv-key">WebDAV 地址</span>
            <code class="kv-val">{{ builtInDavUrl }}</code>
            <button class="copy-btn" @click="copyText(builtInDavUrl, 'WebDAV 地址')">
              <Copy :size="14" />
              <span>复制</span>
            </button>
          </div>
          <div class="kv-row">
            <span class="kv-key">WebDAV 子目录</span>
            <code class="kv-val">{{ status?.webDavDefaultDir || 'legado' }}</code>
            <button
              class="copy-btn"
              @click="copyText(status?.webDavDefaultDir || 'legado', '子目录名')"
            >
              <Copy :size="14" />
              <span>复制</span>
            </button>
          </div>
          <div class="kv-row">
            <span class="kv-key">账号</span>
            <code class="kv-val">{{ status?.webDavUsername || 'admin' }}</code>
            <span class="kv-hint">密码即服务器登录密码</span>
          </div>
        </div>

        <div class="guide-steps">
          <div class="guide-title">Android Legado / Legado-MD3 配置步骤</div>
          <ol>
            <li>打开 App → <strong>我的 → 备份与恢复</strong>，填入上方地址、账号、密码并勾选<strong>同步阅读进度</strong>。</li>
            <li>点一次 App 内的<strong>备份</strong>：服务器将自动解析上传的 <code>backup*.zip</code> 导入书架、书源与替换规则（不会覆盖网页端更新的阅读进度）。</li>
            <li>此后在 App 翻页或网页翻页，双方都会实时读写 <code>/dav/{{ status?.webDavDefaultDir || 'legado' }}/bookProgress/</code>。</li>
          </ol>
        </div>

        <div class="card-foot">
          <button class="btn btn-outlined" :disabled="exportingBuiltIn" @click="exportBackup('builtin')">
            <Archive :size="15" />
            <span>{{ exportingBuiltIn ? '正在生成…' : '生成备份到内置 WebDAV' }}</span>
          </button>
          <a href="/api/server/exportZip" class="btn btn-ghost" style="text-decoration: none">
            <Download :size="15" />
            <span>下载兼容 backup.zip</span>
          </a>
        </div>
      </section>

      <!-- Card 2: External WebDAV Client (Mode B - Nutstore / Alist / Nextcloud) -->
      <section class="card surface-card">
        <div class="card-head">
          <div class="card-title-row">
            <Cloud :size="20" class="accent-ico" />
            <h2>模式 B：对接外部 WebDAV</h2>
            <span v-if="extForm.configured" class="badge">已启用</span>
          </div>
          <p class="card-desc">
            若手机端已经使用坚果云、Alist / OpenList 或 Nextcloud 同步，可在此填写完全相同的 WebDAV 信息，服务器将定时与外部网盘双向同步。
          </p>
        </div>

        <form class="ext-form" @submit.prevent="saveExternalConfig">
          <label class="field-label">
            <span>WebDAV 地址</span>
            <input
              v-model="extForm.url"
              class="field-input"
              placeholder="例如 https://dav.jianguoyun.com/dav/"
            />
          </label>
          <div class="two-col">
            <label class="field-label">
              <span>账号</span>
              <input v-model="extForm.account" class="field-input" placeholder="邮箱或用户名" />
            </label>
            <label class="field-label">
              <span>密码 / 应用授权码</span>
              <input
                v-model="extForm.password"
                class="field-input"
                type="password"
                :placeholder="extForm.hasPassword ? '已保存（留空保持不变）' : '输入密码'"
              />
            </label>
          </div>
          <div class="two-col">
            <label class="field-label">
              <span>备份子目录</span>
              <input v-model="extForm.dir" class="field-input" placeholder="legado" />
            </label>
            <label class="field-label">
              <span>后台同步周期（秒）</span>
              <input
                v-model.number="extForm.syncIntervalSeconds"
                class="field-input"
                type="number"
                min="0"
                step="30"
              />
            </label>
          </div>

          <div class="check-row">
            <label class="chk">
              <input v-model="extForm.syncBookProgress" type="checkbox" />
              <span>双向同步阅读进度</span>
            </label>
            <label class="chk">
              <input v-model="extForm.syncBookProgressPlus" type="checkbox" />
              <span>开启进度增强（允许回退同步）</span>
            </label>
            <label class="chk">
              <input v-model="extForm.autoSyncBackup" type="checkbox" />
              <span>自动监测最新备份包并增量合并书架</span>
            </label>
            <label class="chk">
              <input v-model="extForm.autoSyncReadRecord" type="checkbox" />
              <span>同步阅读时长统计（readRecord）</span>
            </label>
          </div>

          <div class="card-foot">
            <button type="submit" class="btn btn-primary" :disabled="savingExt">
              <span>{{ savingExt ? '保存中…' : '保存配置' }}</span>
            </button>
            <button
              type="button"
              class="btn btn-outlined"
              :disabled="testingExt || !extForm.url"
              @click="testExternal"
            >
              <span>{{ testingExt ? '检测中…' : '测试连通性' }}</span>
            </button>
            <button
              v-if="extForm.configured"
              type="button"
              class="btn btn-ghost"
              @click="exportBackup('external')"
            >
              <span>上传备份到外部</span>
            </button>
          </div>
        </form>
      </section>

      <!-- Card 3: Local Books & Backup ZIP Drag-and-Drop Uploader -->
      <section class="card surface-card">
        <div class="card-head">
          <div class="card-title-row">
            <FileUp :size="20" class="accent-ico" />
            <h2>本地传书 & 导入 Legado 备份</h2>
          </div>
          <p class="card-desc">
            拖放文件即可自动识别：支持 Legado <code>backup*.zip</code> 一键恢复，或上传 <code>TXT / EPUB / MOBI / AZW3 / UMD / MD</code> 本地小说直接阅读。
          </p>
        </div>

        <div
          class="drop-zone"
          :class="{ dragging }"
          @dragover.prevent="dragging = true"
          @dragleave.prevent="dragging = false"
          @drop.prevent="onDropFiles"
          @click="fileInputRef?.click()"
        >
          <UploadCloud :size="34" class="drop-ico" />
          <div class="drop-title">
            {{ uploading ? `正在上传处理 ${uploadName}…` : '点击选择或将文件拖放到此处' }}
          </div>
          <div class="drop-sub">支持 .zip（Legado 备份）以及 .txt / .epub / .mobi / .azw3 / .umd / .md</div>
          <input
            ref="fileInputRef"
            type="file"
            multiple
            accept=".zip,.txt,.epub,.mobi,.azw3,.umd,.md"
            style="display: none"
            @change="onFileSelect"
          />
        </div>

        <div v-if="lastImportSummary" class="import-summary">
          <strong>最近一次备份导入统计：</strong>
          新增书籍 {{ lastImportSummary.booksImported }} 本，更新 {{ lastImportSummary.booksUpdated }} 本，
          书源 {{ lastImportSummary.bookSourcesImported }} 条，订阅源 {{ lastImportSummary.rssSourcesImported }} 条，
          替换规则 {{ lastImportSummary.replaceRulesImported }} 条<template v-if="lastImportSummary.readRecordsImported">，阅读时长记录 {{ lastImportSummary.readRecordsImported }} 条</template>。
        </div>
      </section>

      <!-- Card 4: Available Backups List -->
      <section class="card surface-card">
        <div class="card-head">
          <div class="card-title-row">
            <History :size="20" class="accent-ico" />
            <h2>云端备份快照</h2>
          </div>
          <p class="card-desc">
            展示内置 WebDAV 及外部网盘中已有的 Legado 备份包，可随时一键恢复导入书架与书源。
          </p>
        </div>

        <div class="backup-list">
          <div
            v-for="b in status?.builtInBackups || []"
            :key="b.relativePath"
            class="backup-row"
          >
            <div class="backup-meta">
              <span class="backup-name">{{ b.name }}</span>
              <span class="backup-sub">
                内置 WebDAV · {{ formatSize(b.size) }} · {{ new Date(b.lastModified).toLocaleString() }}
              </span>
            </div>
            <button
              class="btn btn-tonal btn-sm"
              :disabled="importingName === b.relativePath"
              @click="restoreBackup('builtin', b.relativePath)"
            >
              {{ importingName === b.relativePath ? '导入中…' : '导入恢复' }}
            </button>
          </div>

          <div v-for="name in externalBackups" :key="name" class="backup-row">
            <div class="backup-meta">
              <span class="backup-name">{{ name }}</span>
              <span class="backup-sub">外部 WebDAV</span>
            </div>
            <button
              class="btn btn-tonal btn-sm"
              :disabled="importingName === name"
              @click="restoreBackup('external', name)"
            >
              {{ importingName === name ? '导入中…' : '导入恢复' }}
            </button>
          </div>

          <div
            v-if="(status?.builtInBackups?.length || 0) === 0 && externalBackups.length === 0"
            class="empty-backups"
          >
            暂无备份快照。你可以点击“生成备份到内置 WebDAV”或在手机端 Legado 执行一次 WebDAV 备份。
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  Archive,
  Cloud,
  Copy,
  Download,
  FileUp,
  History,
  Server,
  Upload,
  UploadCloud,
} from 'lucide-vue-next'
import SubPageHeader from '@/components/SubPageHeader.vue'
import { api } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useReaderStore } from '@/stores/reader'
import { useToastStore } from '@/stores/toast'
import type { BackupImportSummary, ExternalWebDavSettings, SyncStatusResponse } from '@/types'

const app = useAppStore()
const reader = useReaderStore()
const toast = useToastStore()

const status = ref<SyncStatusResponse | null>(null)
const externalBackups = ref<string[]>([])
const pulling = ref(false)
const pushing = ref(false)
const savingExt = ref(false)
const testingExt = ref(false)
const exportingBuiltIn = ref(false)
const importingName = ref<string | null>(null)
const dragging = ref(false)
const uploading = ref(false)
const uploadName = ref('')
const lastImportSummary = ref<BackupImportSummary | null>(null)
const fileInputRef = ref<HTMLInputElement>()

const extForm = reactive<ExternalWebDavSettings>({
  configured: false,
  url: '',
  account: '',
  password: '',
  hasPassword: false,
  dir: 'legado',
  syncBookProgress: true,
  syncBookProgressPlus: false,
  autoSyncBackup: true,
  autoSyncReadRecord: true,
  syncIntervalSeconds: 300,
})

const builtInDavUrl = computed(() => `${location.origin}/dav/`)

async function loadAll() {
  try {
    const res = await api.getSyncStatus()
    if (res.isSuccess && res.data) {
      status.value = res.data
      app.syncStatus = res.data
      Object.assign(extForm, {
        ...res.data.externalWebDav,
        password: '',
      })
      if (res.data.externalWebDav.configured) {
        const bRes = await api.listExternalBackups().catch(() => null)
        if (bRes?.isSuccess && Array.isArray(bRes.data)) {
          externalBackups.value = bRes.data
        }
      }
    }
  } catch {
    // handled by 401 interceptor if unauth
  }
}

async function copyText(text: string, label: string) {
  try {
    await navigator.clipboard.writeText(text)
    toast.show(`已复制 ${label}`)
  } catch {
    toast.error('复制失败，请手动选中复制')
  }
}

async function pullProgress() {
  pulling.value = true
  try {
    const res = await api.pullProgress(true)
    if (res.isSuccess) {
      toast.show(res.data?.message || '已拉取进度')
      await reader.loadShelf()
      await loadAll()
    } else {
      toast.error(res.errorMsg || '拉取失败')
    }
  } finally {
    pulling.value = false
  }
}

async function pushProgress() {
  pushing.value = true
  try {
    const res = await api.pushProgress()
    if (res.isSuccess) {
      toast.show(res.data?.message || '已推送进度')
      await loadAll()
    } else {
      toast.error(res.errorMsg || '推送失败')
    }
  } finally {
    pushing.value = false
  }
}

async function saveExternalConfig() {
  savingExt.value = true
  try {
    const res = await api.saveExternalWebDav({ ...extForm })
    if (res.isSuccess) {
      toast.show('外部 WebDAV 配置已保存')
      await loadAll()
    } else {
      toast.error(res.errorMsg || '保存失败')
    }
  } finally {
    savingExt.value = false
  }
}

async function testExternal() {
  testingExt.value = true
  try {
    const res = await api.testExternalWebDav({ ...extForm })
    if (res.isSuccess) toast.show(res.data || '连接成功')
    else toast.error(res.errorMsg || '连接测试失败')
  } catch {
    toast.error('连接测试异常')
  } finally {
    testingExt.value = false
  }
}

async function exportBackup(target: 'builtin' | 'external') {
  exportingBuiltIn.value = true
  try {
    const res = await api.exportBackup(target)
    if (res.isSuccess) {
      toast.show(`已生成备份：${res.data?.fileName}`)
      await loadAll()
    } else {
      toast.error(res.errorMsg || '导出失败')
    }
  } finally {
    exportingBuiltIn.value = false
  }
}

async function restoreBackup(source: 'builtin' | 'external', name: string) {
  importingName.value = name
  try {
    const res = await api.importBackup(source, name)
    if (res.isSuccess && res.data) {
      lastImportSummary.value = res.data
      toast.show(`导入成功：新增 ${res.data.booksImported} 本书，更新 ${res.data.booksUpdated} 本`)
      await reader.loadShelf()
    } else {
      toast.error(res.errorMsg || '导入失败')
    }
  } catch {
    toast.error('导入备份失败')
  } finally {
    importingName.value = null
  }
}

async function handleFiles(files: FileList | File[]) {
  const list = Array.from(files)
  if (list.length === 0) return
  uploading.value = true
  try {
    for (const f of list) {
      uploadName.value = f.name
      if (f.name.toLowerCase().endsWith('.zip')) {
        const res = await api.importZip(f)
        if (res.isSuccess && res.data) {
          lastImportSummary.value = res.data
          toast.show(`已恢复备份《${f.name}》`)
        } else {
          toast.error(res.errorMsg || `导入 ${f.name} 失败`)
        }
      } else {
        const res = await api.addLocalBook(f)
        if (res.isSuccess && res.data) {
          toast.show(`已上传本地书《${res.data.name}》`)
        } else {
          toast.error(res.errorMsg || `上传 ${f.name} 失败`)
        }
      }
    }
    await reader.loadShelf()
    await loadAll()
  } catch {
    toast.error('文件上传失败')
  } finally {
    uploading.value = false
    uploadName.value = ''
  }
}

function onDropFiles(e: DragEvent) {
  dragging.value = false
  if (e.dataTransfer?.files) handleFiles(e.dataTransfer.files)
}

function onFileSelect(e: Event) {
  const input = e.target as HTMLInputElement
  if (input.files) handleFiles(input.files)
  input.value = ''
}

function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

onMounted(loadAll)
</script>

<style scoped>
.sync-page {
  max-width: 1240px;
  margin: 0 auto;
  padding: 24px 28px 56px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 24px;
}

.page-head h1 {
  margin: 0 0 6px;
  font-size: 24px;
  font-weight: 600;
}

.subtitle {
  margin: 0;
  font-size: 14px;
  color: var(--md-on-surface-variant);
}

.head-btns {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.sync-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px;
}

.card {
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.card-title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.card-title-row h2 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
}

.accent-ico {
  color: var(--md-primary);
}

.badge {
  font-size: 11.5px;
  font-weight: 500;
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--md-secondary-container);
  color: var(--md-on-secondary-container);
}

.badge.primary {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.card-desc {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.65;
  color: var(--md-on-surface-variant);
}

.kv-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 16px;
  border-radius: var(--radius-md);
  background: var(--md-surface-container-low);
}

.kv-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.kv-key {
  width: 98px;
  font-size: 13px;
  color: var(--md-on-surface-variant);
  flex-shrink: 0;
}

.kv-val {
  flex: 1;
  min-width: 140px;
  font-family: var(--font-mono);
  font-size: 13px;
  word-break: break-all;
}

.kv-hint {
  font-size: 12px;
  color: var(--md-on-surface-variant);
}

.copy-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 10px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-elevated);
  font-size: 12px;
}

.guide-steps {
  padding: 12px 16px;
  border-radius: var(--radius-md);
  border: 1px dashed var(--md-outline-variant);
  font-size: 13px;
  line-height: 1.7;
  color: var(--md-on-surface-variant);
}

.guide-title {
  font-weight: 600;
  color: var(--md-on-surface);
  margin-bottom: 4px;
}

.guide-steps ol {
  margin: 0;
  padding-left: 18px;
}

.guide-steps code,
.card-desc code {
  font-family: var(--font-mono);
  font-size: 12px;
  padding: 1px 5px;
  border-radius: 5px;
  background: var(--md-surface-container);
}

.ext-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.field-label {
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
}

.check-row {
  display: flex;
  gap: 18px;
  flex-wrap: wrap;
  padding: 4px 0;
}

.chk {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 13.5px;
  cursor: pointer;
}

.card-foot {
  margin-top: auto;
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.drop-zone {
  padding: 36px 20px;
  border: 2px dashed var(--md-outline);
  border-radius: 16px;
  background: var(--md-surface-container-low);
  text-align: center;
  cursor: pointer;
  transition: border-color 160ms, background-color 160ms;
}

.drop-zone:hover,
.drop-zone.dragging {
  border-color: var(--md-primary);
  background: var(--md-primary-container);
}

.drop-ico {
  color: var(--md-primary);
  margin-bottom: 8px;
}

.drop-title {
  font-size: 15px;
  font-weight: 600;
  margin-bottom: 4px;
}

.drop-sub {
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
}

.import-summary {
  padding: 11px 14px;
  border-radius: var(--radius-md);
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  font-size: 13px;
  line-height: 1.6;
}

.backup-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 300px;
  overflow-y: auto;
}

.backup-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 14px;
  border-radius: var(--radius-md);
  background: var(--md-surface-container-low);
}

.backup-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.backup-name {
  font-size: 13.5px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.backup-sub {
  font-size: 12px;
  color: var(--md-on-surface-variant);
}

.empty-backups {
  padding: 28px 12px;
  text-align: center;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
}

.btn-sm {
  min-height: 32px;
  padding: 0 12px;
  font-size: 12.5px;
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

@media (max-width: 960px) {
  .sync-grid {
    grid-template-columns: 1fr;
  }
  .sync-page {
    padding: 16px;
  }
  .two-col {
    grid-template-columns: 1fr;
  }
}
</style>
