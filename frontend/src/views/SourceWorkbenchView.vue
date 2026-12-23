<template>
  <div class="source-page">
    <SubPageHeader title="书源与订阅源管理" />
    <header class="source-top">
      <div class="seg-tabs">
        <button :class="{ active: kind === 'book' }" @click="switchKind('book')">
          书源管理 ({{ bookSources.length }})
        </button>
        <button :class="{ active: kind === 'rss' }" @click="switchKind('rss')">
          订阅源管理 ({{ rssSources.length }})
        </button>
      </div>

      <div class="top-actions">
        <button class="btn btn-outlined" @click="importJsonDialog">
          <Upload :size="15" />
          <span>批量导入 JSON</span>
        </button>
        <button class="btn btn-outlined" @click="exportAllJson">
          <Download :size="15" />
          <span>导出 JSON</span>
        </button>
        <button class="btn btn-primary" @click="createNew">
          <Plus :size="15" />
          <span>新建{{ kind === 'book' ? '书源' : '订阅源' }}</span>
        </button>
      </div>
    </header>

    <div class="workbench">
      <!-- Left source list -->
      <section class="list-pane surface-card">
        <div class="list-search">
          <Search :size="15" class="ico" />
          <input v-model="filter" class="field-input pad-left" placeholder="筛选名称、分组或 URL…" />
        </div>
        <div class="source-list">
          <button
            v-for="item in filteredList"
            :key="sourceUrlOf(item)"
            class="source-row"
            :class="{ active: selectedUrl === sourceUrlOf(item), disabled: item.enabled === false }"
            @click="selectItem(item)"
          >
            <div class="row-top">
              <span class="row-name">{{ sourceNameOf(item) }}</span>
              <span v-if="sourceGroupOf(item)" class="row-group">{{ sourceGroupOf(item) }}</span>
            </div>
            <div class="row-url">{{ sourceUrlOf(item) }}</div>
          </button>
          <div v-if="filteredList.length === 0" class="empty-msg">
            暂无{{ kind === 'book' ? '书源' : '订阅源' }}，可点击右上角“批量导入 JSON”或在同步页导入 Legado 备份。
          </div>
        </div>
      </section>

      <!-- Right editor + WS debugger -->
      <section class="editor-pane surface-card">
        <div class="editor-head">
          <div class="editor-title">
            {{ selectedUrl ? sourceNameOf(draftObj) || '编辑源' : '新建源' }}
          </div>
          <div class="editor-btns">
            <button class="btn btn-primary btn-sm" :disabled="saving" @click="saveCurrent">
              <Save :size="14" />
              <span>{{ saving ? '保存中…' : '保存' }}</span>
            </button>
            <button
              v-if="selectedUrl"
              class="btn btn-danger btn-sm"
              @click="deleteCurrent"
            >
              <Trash2 :size="14" />
              <span>删除</span>
            </button>
          </div>
        </div>

        <textarea
          v-model="rawJson"
          class="json-editor"
          spellcheck="false"
          placeholder="在此编辑 Legado 标准 JSON 书源定义…"
        />

        <!-- Live WebSocket Debug Console -->
        <div class="debug-panel">
          <div class="debug-bar">
            <input
              v-model="debugKey"
              class="field-input"
              :placeholder="kind === 'book' ? '输入书名、作者或目录 URL 进行实时调试…' : '调试参数（可留空）'"
              @keydown.enter.prevent="runDebug"
            />
            <button
              class="btn btn-tonal"
              :disabled="!selectedUrl || debugging"
              @click="runDebug"
            >
              <Play :size="15" />
              <span>{{ debugging ? '调试中…' : '运行调试' }}</span>
            </button>
            <button v-if="debugging" class="btn btn-outlined" @click="stopDebug">停止</button>
          </div>
          <pre v-if="debugLogs.length > 0" class="debug-logs">{{ debugLogs.join('\n') }}</pre>
        </div>
      </section>
    </div>

    <!-- Batch JSON Import Modal -->
    <Teleport to="body">
      <div v-if="showImportModal" class="modal-mask" @click.self="showImportModal = false">
        <div class="modal-box surface-card">
          <h3>批量导入{{ kind === 'book' ? '书源' : '订阅源' }} JSON</h3>
          <p class="modal-hint">粘贴单个 JSON 对象或 JSON 数组，兼容 Legado 3.x / Legado-MD3 格式。</p>
          <textarea
            v-model="importText"
            class="json-editor small"
            placeholder="[{ &quot;bookSourceUrl&quot;: &quot;https://...&quot;, ... }]"
          />
          <div class="modal-actions">
            <button class="btn btn-outlined" @click="showImportModal = false">取消</button>
            <button class="btn btn-primary" @click="submitBatchImport">导入</button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Download, Play, Plus, Save, Search, Trash2, Upload } from 'lucide-vue-next'
import SubPageHeader from '@/components/SubPageHeader.vue'
import { api } from '@/api/client'
import { useToastStore } from '@/stores/toast'
import type { BookSource, RssSource } from '@/types'

const route = useRoute()
const toast = useToastStore()

const kind = ref<'book' | 'rss'>(route.path.includes('rss') ? 'rss' : 'book')
const bookSources = ref<BookSource[]>([])
const rssSources = ref<RssSource[]>([])
const filter = ref('')
const selectedUrl = ref('')
const rawJson = ref('')
const saving = ref(false)

// Import modal
const showImportModal = ref(false)
const importText = ref('')

// Debug WS
const debugKey = ref('')
const debugging = ref(false)
const debugLogs = ref<string[]>([])
let debugWs: WebSocket | null = null

const currentList = computed<(BookSource | RssSource)[]>(() =>
  kind.value === 'book' ? bookSources.value : rssSources.value,
)

function sourceUrlOf(item: any): string {
  return String(item?.bookSourceUrl || item?.sourceUrl || '')
}
function sourceNameOf(item: any): string {
  return String(item?.bookSourceName || item?.sourceName || '未命名')
}
function sourceGroupOf(item: any): string {
  return String(item?.bookSourceGroup || item?.sourceGroup || '')
}

const draftObj = computed(() => {
  try {
    return JSON.parse(rawJson.value)
  } catch {
    return {}
  }
})

const filteredList = computed(() => {
  const q = filter.value.trim().toLowerCase()
  if (!q) return currentList.value
  return currentList.value.filter(
    item =>
      sourceNameOf(item).toLowerCase().includes(q) ||
      sourceGroupOf(item).toLowerCase().includes(q) ||
      sourceUrlOf(item).toLowerCase().includes(q),
  )
})

async function loadSources() {
  try {
    const [bRes, rRes] = await Promise.all([api.getBookSources(), api.getRssSources()])
    if (bRes.isSuccess && Array.isArray(bRes.data)) bookSources.value = bRes.data
    if (rRes.isSuccess && Array.isArray(rRes.data)) rssSources.value = rRes.data
    if (!selectedUrl.value && currentList.value.length > 0) {
      selectItem(currentList.value[0])
    }
  } catch {
    // 401 handled globally
  }
}

function switchKind(next: 'book' | 'rss') {
  stopDebug()
  kind.value = next
  selectedUrl.value = ''
  rawJson.value = ''
  debugLogs.value = []
  if (currentList.value.length > 0) selectItem(currentList.value[0])
}

function selectItem(item: BookSource | RssSource) {
  selectedUrl.value = sourceUrlOf(item)
  rawJson.value = JSON.stringify(item, null, 2)
  debugLogs.value = []
}

function createNew() {
  selectedUrl.value = ''
  if (kind.value === 'book') {
    rawJson.value = JSON.stringify(
      {
        bookSourceUrl: 'https://example.com',
        bookSourceName: '新建书源',
        bookSourceGroup: '',
        bookSourceType: 0,
        enabled: true,
        searchUrl: '/search?q={{key}}',
        ruleSearch: { bookList: '', name: '', author: '', bookUrl: '' },
        ruleBookInfo: { name: '', author: '', intro: '', coverUrl: '', tocUrl: '' },
        ruleToc: { chapterList: '', chapterName: '', chapterUrl: '' },
        ruleContent: { content: '' },
      },
      null,
      2,
    )
  } else {
    rawJson.value = JSON.stringify(
      {
        sourceUrl: 'https://example.com/rss',
        sourceName: '新建订阅源',
        sourceGroup: '',
        enabled: true,
      },
      null,
      2,
    )
  }
}

async function saveCurrent() {
  let parsed: any
  try {
    parsed = JSON.parse(rawJson.value)
  } catch (e: any) {
    toast.error(`JSON 格式错误：${e.message}`)
    return
  }
  saving.value = true
  try {
    const res =
      kind.value === 'book'
        ? await api.saveBookSource(parsed)
        : await api.saveRssSource(parsed)
    if (res.isSuccess) {
      toast.show('已保存')
      selectedUrl.value = sourceUrlOf(parsed)
      await loadSources()
    } else {
      toast.error(res.errorMsg || '保存失败')
    }
  } finally {
    saving.value = false
  }
}

async function deleteCurrent() {
  const item = currentList.value.find(s => sourceUrlOf(s) === selectedUrl.value)
  if (!item) return
  if (!window.confirm(`确定删除“${sourceNameOf(item)}”吗？`)) return
  const res =
    kind.value === 'book'
      ? await api.deleteBookSources([item as BookSource])
      : await api.deleteRssSources([item as RssSource])
  if (res.isSuccess) {
    toast.show('已删除')
    selectedUrl.value = ''
    rawJson.value = ''
    await loadSources()
  } else {
    toast.error(res.errorMsg || '删除失败')
  }
}

function importJsonDialog() {
  importText.value = ''
  showImportModal.value = true
}

async function submitBatchImport() {
  let parsed: any
  try {
    parsed = JSON.parse(importText.value)
  } catch (e: any) {
    toast.error(`JSON 解析失败：${e.message}`)
    return
  }
  const arr = Array.isArray(parsed) ? parsed : [parsed]
  const res =
    kind.value === 'book'
      ? await api.saveBookSources(arr)
      : await api.saveRssSources(arr)
  if (res.isSuccess) {
    toast.show(`成功导入 ${arr.length} 条`)
    showImportModal.value = false
    await loadSources()
  } else {
    toast.error(res.errorMsg || '导入失败')
  }
}

function exportAllJson() {
  const blob = new Blob([JSON.stringify(currentList.value, null, 2)], {
    type: 'application/json',
  })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = kind.value === 'book' ? 'bookSource.json' : 'rssSource.json'
  a.click()
  URL.revokeObjectURL(url)
}

function runDebug() {
  if (!selectedUrl.value) return
  stopDebug()
  debugLogs.value = [`[启动调试] ${selectedUrl.value} ...`]
  debugging.value = true
  debugWs = api.debugSourceWs(
    kind.value,
    selectedUrl.value,
    debugKey.value.trim(),
    line => debugLogs.value.push(line),
    () => {
      debugging.value = false
    },
  )
}

function stopDebug() {
  if (debugWs) {
    debugWs.close()
    debugWs = null
  }
  debugging.value = false
}

onMounted(loadSources)
onBeforeUnmount(stopDebug)
</script>

<style scoped>
.source-page {
  max-width: 1360px;
  margin: 0 auto;
  padding: 20px 26px 40px;
  display: flex;
  flex-direction: column;
  gap: 18px;
  height: calc(100vh - 8px);
}

.source-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.seg-tabs {
  display: inline-flex;
  padding: 4px;
  border-radius: var(--radius-pill);
  background: var(--md-surface-container-low);
  border: 1px solid var(--md-outline-variant);
}

.seg-tabs button {
  height: 34px;
  padding: 0 16px;
  border-radius: var(--radius-pill);
  border: none;
  background: transparent;
  font-size: 13.5px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
}

.seg-tabs button.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.top-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.workbench {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 320px 1fr;
  gap: 16px;
}

.list-pane {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  padding: 12px;
  gap: 10px;
}

.list-search {
  position: relative;
}

.list-search .ico {
  position: absolute;
  left: 12px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--md-on-surface-variant);
}

.pad-left {
  padding-left: 34px;
}

.source-list {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.source-row {
  text-align: left;
  padding: 10px 12px;
  border-radius: 12px;
  border: 1px solid transparent;
  background: transparent;
}

.source-row:hover {
  background: var(--md-surface-container-low);
}

.source-row.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.source-row.disabled {
  opacity: 0.55;
}

.row-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.row-name {
  font-size: 13.5px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.row-group {
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--md-surface-container);
  color: var(--md-on-surface-variant);
  flex-shrink: 0;
}

.row-url {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  margin-top: 2px;
}

.editor-pane {
  display: flex;
  flex-direction: column;
  padding: 16px;
  gap: 12px;
  overflow: hidden;
}

.editor-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.editor-title {
  font-size: 15.5px;
  font-weight: 600;
}

.editor-btns {
  display: flex;
  gap: 8px;
}

.json-editor {
  flex: 1;
  min-height: 220px;
  resize: none;
  padding: 14px;
  border-radius: 12px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  font-family: var(--font-mono);
  font-size: 12.5px;
  line-height: 1.55;
}

.json-editor.small {
  min-height: 260px;
  width: 100%;
}

.debug-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.debug-bar {
  display: flex;
  gap: 8px;
}

.debug-logs {
  margin: 0;
  max-height: 180px;
  overflow: auto;
  padding: 12px;
  border-radius: 10px;
  background: #14171a;
  color: #cbd5e1;
  font-family: var(--font-mono);
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
}

.empty-msg {
  padding: 32px 12px;
  text-align: center;
  font-size: 13px;
  color: var(--md-on-surface-variant);
}

.modal-mask {
  position: fixed;
  inset: 0;
  z-index: 1100;
  background: rgba(0, 0, 0, 0.44);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.modal-box {
  width: min(620px, 100%);
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.modal-box h3 {
  margin: 0;
}

.modal-hint {
  margin: 0;
  font-size: 13px;
  color: var(--md-on-surface-variant);
}

.modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.btn-sm {
  min-height: 32px;
  padding: 0 12px;
  font-size: 12.5px;
}

@media (max-width: 900px) {
  .source-page {
    height: auto;
    padding: 16px;
  }
  .workbench {
    grid-template-columns: 1fr;
  }
  .list-pane {
    max-height: 280px;
  }
}
</style>
