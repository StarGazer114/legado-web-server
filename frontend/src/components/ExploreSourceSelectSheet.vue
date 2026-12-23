<template>
  <Teleport to="body">
    <Transition name="sheet-fade">
      <div v-if="show" class="sheet-backdrop" @click.self="$emit('close')">
        <div class="sheet-panel" role="dialog" aria-modal="true" aria-label="选择发现书源与排版">
          <div class="sheet-head">
            <span class="sheet-title">书源与排版设置</span>
            <button class="icon-btn" aria-label="关闭" @click="$emit('close')">
              <X :size="18" />
            </button>
          </div>

          <!-- Layout toggle & Grid column stepper (mirrors ExploreSourceSelectSheet.kt) -->
          <div class="layout-row">
            <button class="layout-card" @click="$emit('toggle-layout')">
              <LayoutGrid v-if="layoutMode === 'grid'" :size="18" />
              <List v-else :size="18" />
              <div class="layout-text">
                <span class="layout-label">排版模式</span>
                <span class="layout-val">{{ layoutMode === 'grid' ? '封面网格' : '列表详情' }}</span>
              </div>
            </button>

            <div v-if="layoutMode === 'grid'" class="stepper-card">
              <button
                class="step-btn"
                :disabled="gridCount <= 2"
                aria-label="减少列数"
                @click="$emit('update:gridCount', Math.max(2, gridCount - 1))"
              >
                <Minus :size="15" />
              </button>
              <span class="step-val">{{ gridCount }} 列</span>
              <button
                class="step-btn"
                :disabled="gridCount >= 5"
                aria-label="增加列数"
                @click="$emit('update:gridCount', Math.min(5, gridCount + 1))"
              >
                <Plus :size="15" />
              </button>
            </div>
          </div>

          <!-- Search box -->
          <div class="sheet-search">
            <Search :size="16" class="search-ico" />
            <input
              v-model="query"
              class="search-input"
              type="search"
              placeholder="筛选发现书源名称、分组或网址…"
            />
            <button v-if="query" class="clear-btn" aria-label="清空" @click="query = ''">
              <X :size="14" />
            </button>
          </div>

          <!-- Source selection list -->
          <div class="source-list">
            <div v-if="filteredSources.length === 0" class="empty-hint">
              没有匹配的发现书源
            </div>
            <button
              v-for="src in filteredSources"
              :key="src.bookSourceUrl"
              class="source-item"
              :class="{ active: src.bookSourceUrl === selectedSourceUrl }"
              @click="select(src)"
            >
              <div class="source-item-main">
                <span class="source-item-name">{{ src.bookSourceName }}</span>
                <span v-if="src.bookSourceGroup" class="source-item-group">{{ src.bookSourceGroup }}</span>
              </div>
              <Check v-if="src.bookSourceUrl === selectedSourceUrl" :size="17" class="check-ico" />
            </button>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { Check, LayoutGrid, List, Minus, Plus, Search, X } from 'lucide-vue-next'
import type { ExploreSourceItem } from '@/types'

const props = defineProps<{
  show: boolean
  sources: ExploreSourceItem[]
  selectedSourceUrl: string | null
  layoutMode: 'list' | 'grid'
  gridCount: number
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'select', source: ExploreSourceItem): void
  (e: 'toggle-layout'): void
  (e: 'update:gridCount', count: number): void
}>()

const query = ref('')

const filteredSources = computed(() => {
  const q = query.value.trim().toLowerCase()
  if (!q) return props.sources
  return props.sources.filter(
    s =>
      s.bookSourceName.toLowerCase().includes(q) ||
      s.bookSourceUrl.toLowerCase().includes(q) ||
      (s.bookSourceGroup || '').toLowerCase().includes(q),
  )
})

function select(src: ExploreSourceItem) {
  emit('select', src)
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
  width: min(520px, 100%);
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
}

.sheet-title {
  font-size: 16px;
  font-weight: 700;
}

.layout-row {
  display: flex;
  gap: 8px;
  align-items: stretch;
}

.layout-card {
  flex: 1;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  border-radius: 16px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  color: var(--md-on-surface);
  text-align: left;
  cursor: pointer;
}

.layout-card:hover {
  background: var(--md-surface-container);
}

.layout-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.layout-label {
  font-size: 13px;
  font-weight: 600;
}

.layout-val {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
}

.stepper-card {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  border-radius: 16px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
}

.step-btn {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  border: none;
  background: var(--md-surface-container-high);
  color: var(--md-on-surface);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.step-btn:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.step-val {
  font-size: 13px;
  font-weight: 600;
  min-width: 34px;
  text-align: center;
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
  flex-shrink: 0;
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

.source-list {
  flex: 1;
  min-height: 180px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-right: 2px;
}

.empty-hint {
  padding: 36px 0;
  text-align: center;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
}

.source-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 11px 14px;
  border-radius: 14px;
  border: 1px solid transparent;
  background: var(--md-surface-container-low);
  color: var(--md-on-surface);
  text-align: left;
  cursor: pointer;
  transition: background-color 140ms;
}

.source-item:hover {
  background: var(--md-surface-container);
}

.source-item.active {
  background: color-mix(in srgb, var(--md-primary-container) 62%, transparent);
  border-color: color-mix(in srgb, var(--md-primary) 35%, transparent);
}

.source-item-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.source-item-name {
  font-size: 14px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.source-item-group {
  font-size: 11.5px;
  color: var(--md-on-surface-variant);
}

.check-ico {
  color: var(--md-primary);
  flex-shrink: 0;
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
