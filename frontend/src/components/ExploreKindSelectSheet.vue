<template>
  <Teleport to="body">
    <Transition name="sheet-fade">
      <div v-if="show" class="sheet-backdrop" @click.self="$emit('close')">
        <div class="sheet-panel" role="dialog" aria-modal="true" aria-label="选择发现分类">
          <div class="sheet-head">
            <div class="sheet-title-wrap">
              <span class="sheet-title">选择分类</span>
              <span v-if="sourceName" class="sheet-sub">{{ sourceName }}</span>
            </div>
            <div class="head-actions">
              <button
                class="icon-btn"
                title="刷新分类缓存"
                aria-label="刷新分类缓存"
                @click="$emit('refresh')"
              >
                <RefreshCw :size="17" :class="{ spin: loading }" />
              </button>
              <button class="icon-btn" aria-label="关闭" @click="$emit('close')">
                <X :size="18" />
              </button>
            </div>
          </div>

          <div class="sheet-search">
            <Search :size="16" class="search-ico" />
            <input
              v-model="query"
              class="search-input"
              type="search"
              placeholder="搜索分类名称…"
            />
            <button v-if="query" class="clear-btn" aria-label="清空" @click="query = ''">
              <X :size="14" />
            </button>
          </div>

          <div class="kinds-scroll">
            <div v-if="rows.length === 0" class="empty-hint">
              没有匹配的分类
            </div>
            <div v-for="(row, rIdx) in rows" :key="rIdx" class="kind-grid-row">
              <template v-for="(cell, cIdx) in row" :key="`${rIdx}-${cIdx}`">
                <div
                  v-if="isSectionHeaderKind(cell.kind)"
                  class="kind-section-label"
                  :style="{ gridColumn: `span ${cell.span}` }"
                >
                  {{ cell.kind.displayName || cell.kind.title }}
                </div>
                <button
                  v-else
                  class="kind-chip-btn"
                  :class="{ active: cell.kind.url === selectedKindUrl && cell.kind.title === selectedKindTitle }"
                  :style="{ gridColumn: `span ${cell.span}` }"
                  @click="pick(cell.kind)"
                >
                  {{ cell.kind.displayName || cell.kind.title }}
                </button>
              </template>
            </div>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { RefreshCw, Search, X } from 'lucide-vue-next'
import type { ExploreKindItem } from '@/types'
import { calculateExploreKindRows, isSectionHeaderKind } from '@/utils/exploreLayout'

const props = defineProps<{
  show: boolean
  sourceName?: string
  kinds: ExploreKindItem[]
  selectedKindUrl?: string | null
  selectedKindTitle?: string | null
  loading?: boolean
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'select', kind: ExploreKindItem): void
  (e: 'refresh'): void
}>()

const query = ref('')

const filteredKinds = computed(() => {
  const q = query.value.trim().toLowerCase()
  if (!q) return props.kinds
  return props.kinds.filter(k => {
    if (isSectionHeaderKind(k)) return false
    return (
      k.title.toLowerCase().includes(q) ||
      (k.displayName || '').toLowerCase().includes(q)
    )
  })
})

const rows = computed(() => calculateExploreKindRows(filteredKinds.value, 6))

function pick(kind: ExploreKindItem) {
  emit('select', kind)
  emit('close')
}
</script>

<style scoped>
.sheet-backdrop {
  position: fixed;
  inset: 0;
  z-index: 130;
  background: rgba(0, 0, 0, 0.48);
  backdrop-filter: blur(4px);
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding: 14px;
}

@media (min-width: 720px) {
  .sheet-backdrop {
    align-items: center;
  }
}

.sheet-panel {
  width: min(560px, 100%);
  max-height: 82vh;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 18px 20px;
  border-radius: 26px;
  background: var(--md-surface-elevated);
  border: 1px solid var(--md-outline-variant);
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.25);
}

.sheet-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.sheet-title-wrap {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.sheet-title {
  font-size: 16px;
  font-weight: 700;
}

.sheet-sub {
  font-size: 12px;
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.sheet-search {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 12px;
  height: 40px;
  border-radius: 999px;
  background: var(--md-surface-container);
}

.search-ico {
  color: var(--md-on-surface-variant);
}

.search-input {
  flex: 1;
  border: none;
  background: transparent;
  color: var(--md-on-surface);
  font-size: 13.5px;
  outline: none;
}

.clear-btn {
  border: none;
  background: transparent;
  color: var(--md-on-surface-variant);
  display: inline-flex;
  cursor: pointer;
}

.kinds-scroll {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding-right: 2px;
}

.empty-hint {
  padding: 36px 0;
  text-align: center;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
}

.kind-grid-row {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 7px;
}

.kind-section-label {
  padding: 8px 4px 2px;
  font-size: 12px;
  font-weight: 700;
  color: var(--md-primary);
  letter-spacing: 0.02em;
}

.kind-chip-btn {
  padding: 9px 10px;
  border-radius: 12px;
  border: 1px solid transparent;
  background: var(--md-surface-container-low);
  color: var(--md-on-surface);
  font-size: 13px;
  font-weight: 500;
  text-align: center;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  transition: background-color 140ms, border-color 140ms;
}

.kind-chip-btn:hover {
  background: var(--md-surface-container);
}

.kind-chip-btn.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  font-weight: 600;
}

.spin {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.sheet-fade-enter-active,
.sheet-fade-leave-active {
  transition: opacity 180ms ease;
}
.sheet-fade-enter-from,
.sheet-fade-leave-to {
  opacity: 0;
}
</style>
