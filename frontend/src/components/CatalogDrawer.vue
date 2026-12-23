<template>
  <Teleport to="body">
    <Transition name="drawer-fade">
      <div v-if="visible" class="drawer-backdrop" @click.self="$emit('close')">
        <aside class="catalog-drawer" role="dialog" aria-label="章节目录">
          <div class="drawer-head">
            <div>
              <h3>目录</h3>
              <span class="meta">共 {{ chapters.length }} 章</span>
            </div>
            <div class="head-actions">
              <button
                class="icon-btn"
                title="正序/倒序切换"
                aria-label="正序或倒序切换"
                @click="reversed = !reversed"
              >
                <ArrowUpDown :size="18" :stroke-width="1.75" />
              </button>
              <button
                class="icon-btn"
                title="刷新目录"
                aria-label="刷新目录"
                :disabled="refreshing"
                @click="$emit('refresh')"
              >
                <RefreshCw :size="17" :stroke-width="1.75" :class="{ spin: refreshing }" />
              </button>
              <button class="icon-btn" title="关闭" aria-label="关闭目录" @click="$emit('close')">
                <X :size="19" :stroke-width="1.75" />
              </button>
            </div>
          </div>

          <div v-if="localTotal > 0 || localCachedCount > 0 || localSyncing" class="local-cache-bar">
            <div class="local-bar-text">
              <HardDrive :size="14" class="local-ico" />
              <span v-if="localSyncing">
                同步到本机 {{ localSyncSynced }}/{{ localSyncTotal || localTotal }} 章…
              </span>
              <span v-else-if="localCachedCount > 0">
                本机离线 {{ localCachedCount }}/{{ localTotal || localCachedCount }} 章
                <template v-if="localBytes > 0"> · {{ formatBytes(localBytes) }}</template>
              </span>
              <span v-else>尚未缓存到浏览器本地</span>
            </div>
            <div class="local-bar-actions">
              <button
                class="local-pill-btn"
                :class="{ active: localSyncing }"
                @click="localSyncing ? $emit('cancelLocal') : $emit('syncLocal')"
              >
                <Square v-if="localSyncing" :size="11" />
                <Download v-else :size="12" />
                <span>{{ localSyncing ? '停止' : (localCachedCount > 0 && localCachedCount >= localTotal ? '重同步' : '存到本机') }}</span>
              </button>
              <button
                v-if="localCachedCount > 0 && !localSyncing"
                class="local-icon-btn"
                title="清空本书浏览器本地缓存"
                aria-label="清空本书浏览器本地缓存"
                @click="$emit('clearLocal')"
              >
                <Trash2 :size="13" />
              </button>
            </div>
          </div>

          <div class="search-box">
            <Search :size="15" class="search-icon" />
            <input
              v-model="keyword"
              class="search-input"
              type="search"
              placeholder="搜索章节标题..."
            />
          </div>

          <div ref="listRef" class="chapter-list">
            <button
              v-for="ch in filteredChapters"
              :key="ch.index"
              :data-chapter-idx="ch.index"
              class="chapter-row"
              :class="{
                active: ch.index === currentIndex,
                volume: ch.isVolume,
              }"
              @click="selectChapter(ch.index)"
            >
              <span class="ch-idx">{{ ch.index + 1 }}</span>
              <span class="ch-title">{{ ch.title }}</span>
              <span
                v-if="cachedIndices?.has(ch.index)"
                class="cached-dot"
                title="已保存在浏览器本地"
              />
              <span v-if="ch.index === currentIndex" class="now-pill">当前</span>
            </button>
            <div v-if="filteredChapters.length === 0" class="empty-msg">未找到匹配章节</div>
          </div>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { ArrowUpDown, Download, HardDrive, RefreshCw, Search, Square, Trash2, X } from 'lucide-vue-next'
import type { BookChapter } from '@/types'

const props = defineProps<{
  visible: boolean
  chapters: BookChapter[]
  currentIndex: number
  refreshing?: boolean
  cachedIndices?: ReadonlySet<number>
  localCachedCount?: number
  localTotal?: number
  localBytes?: number
  localSyncing?: boolean
  localSyncSynced?: number
  localSyncTotal?: number
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'select', index: number): void
  (e: 'refresh'): void
  (e: 'syncLocal'): void
  (e: 'cancelLocal'): void
  (e: 'clearLocal'): void
}>()

const localCachedCount = computed(() => props.localCachedCount ?? 0)
const localTotal = computed(() => props.localTotal ?? props.chapters.length)
const localBytes = computed(() => props.localBytes ?? 0)
const localSyncing = computed(() => Boolean(props.localSyncing))
const localSyncSynced = computed(() => props.localSyncSynced ?? localCachedCount.value)
const localSyncTotal = computed(() => props.localSyncTotal ?? localTotal.value)

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

const keyword = ref('')
const reversed = ref(false)
const listRef = ref<HTMLElement>()

const filteredChapters = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  const base = reversed.value ? [...props.chapters].reverse() : props.chapters
  if (!q) return base
  return base.filter(ch => ch.title.toLowerCase().includes(q))
})

watch(
  () => props.visible,
  async open => {
    if (!open) return
    await nextTick()
    const activeEl = listRef.value?.querySelector(`[data-chapter-idx="${props.currentIndex}"]`)
    if (activeEl instanceof HTMLElement) {
      activeEl.scrollIntoView({ block: 'center' })
    }
  },
)

function selectChapter(index: number) {
  emit('select', index)
  emit('close')
}
</script>

<style scoped>
.drawer-backdrop {
  position: fixed;
  inset: 0;
  z-index: 900;
  background: rgba(0, 0, 0, 0.36);
  backdrop-filter: blur(3px);
  display: flex;
  justify-content: flex-start;
}

.catalog-drawer {
  width: min(380px, 90vw);
  height: 100%;
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
  border-right: 1px solid var(--md-outline-variant);
  display: flex;
  flex-direction: column;
  box-shadow: 12px 0 36px rgba(0, 0, 0, 0.16);
}

.drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 14px 10px 20px;
}

.drawer-head h3 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
}

.meta {
  font-size: 12px;
  color: var(--md-on-surface-variant);
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.local-cache-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin: 0 14px 8px;
  padding: 8px 11px;
  border-radius: 12px;
  background: var(--md-surface-container-low);
  border: 1px solid var(--md-outline-variant);
}

.local-bar-text {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--md-on-surface-variant);
  font-variant-numeric: tabular-nums;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.local-ico {
  color: var(--md-primary);
  flex-shrink: 0;
}

.local-bar-actions {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex-shrink: 0;
}

.local-pill-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 26px;
  padding: 0 9px;
  border-radius: 999px;
  border: none;
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  font-size: 11.5px;
  font-weight: 500;
  cursor: pointer;
}

.local-pill-btn.active {
  background: var(--md-primary);
  color: var(--md-on-primary);
}

.local-icon-btn {
  width: 26px;
  height: 26px;
  border-radius: 999px;
  border: none;
  background: transparent;
  color: var(--md-on-surface-variant);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.local-icon-btn:hover {
  background: var(--md-danger-bg);
  color: var(--md-danger);
}

.cached-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--md-primary);
  opacity: 0.72;
  flex-shrink: 0;
}

.search-box {
  position: relative;
  padding: 6px 16px 12px;
}

.search-icon {
  position: absolute;
  left: 28px;
  top: 50%;
  transform: translateY(-60%);
  color: var(--md-on-surface-variant);
  pointer-events: none;
}

.search-input {
  width: 100%;
  padding: 9px 12px 9px 34px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  font-size: 13.5px;
}
.search-input:focus {
  border-color: var(--md-primary);
  outline: none;
}

.chapter-list {
  flex: 1;
  overflow-y: auto;
  padding: 4px 10px 24px;
}

.chapter-row {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 11px 12px;
  border: none;
  border-radius: 10px;
  background: transparent;
  text-align: left;
  font-size: 14px;
  color: var(--md-on-surface);
  transition: background-color 140ms var(--ease-standard);
}

.chapter-row:hover {
  background: var(--md-surface-container-low);
}

.chapter-row.volume {
  font-weight: 600;
  color: var(--md-on-surface-variant);
  margin-top: 6px;
}

.chapter-row.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  font-weight: 600;
}

.ch-idx {
  font-size: 11.5px;
  min-width: 28px;
  color: var(--md-on-surface-variant);
  font-variant-numeric: tabular-nums;
}

.chapter-row.active .ch-idx {
  color: inherit;
  opacity: 0.75;
}

.ch-title {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.now-pill {
  font-size: 11px;
  padding: 2px 7px;
  border-radius: 999px;
  background: var(--md-primary);
  color: var(--md-on-primary);
}

.empty-msg {
  padding: 36px 0;
  text-align: center;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
}

.spin {
  animation: spin 0.9s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.drawer-fade-enter-active,
.drawer-fade-leave-active {
  transition: opacity 200ms var(--ease-standard);
}
.drawer-fade-enter-from,
.drawer-fade-leave-to {
  opacity: 0;
}
</style>
