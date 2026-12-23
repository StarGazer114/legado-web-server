<template>
  <section class="recent-card">
    <!-- Dynamic Cover Monet Radial Glow (replicates RecentBookCoverGlow) -->
    <div
      v-if="activeBook"
      class="cover-glow"
      :style="{
        background: `radial-gradient(circle 190px at 78px 60%, ${activeGlowRgba}, transparent 75%)`,
      }"
      aria-hidden="true"
    />

    <div class="card-top">
      <h2 class="card-heading">最近阅读</h2>
      <div v-if="books.length > 1" class="pager-controls">
        <div class="pill-dots" role="tablist" aria-label="切换最近阅读书籍">
          <button
            v-for="(b, idx) in books"
            :key="b.bookUrl"
            class="pill-dot"
            :class="{ active: idx === currentIndex }"
            :aria-label="`切换到 ${b.name}`"
            @click.stop="currentIndex = idx"
          />
        </div>
        <div class="arrow-pair">
          <button
            class="mini-arrow"
            :disabled="currentIndex <= 0"
            aria-label="上一本"
            @click.stop="prev"
          >
            <ChevronLeft :size="16" />
          </button>
          <button
            class="mini-arrow"
            :disabled="currentIndex >= books.length - 1"
            aria-label="下一本"
            @click.stop="next"
          >
            <ChevronRight :size="16" />
          </button>
        </div>
      </div>
    </div>

    <div v-if="!activeBook" class="empty-recent">
      <span>暂无阅读记录，前往「书架」或「设置 → 同步与本地传书」导入书籍</span>
    </div>

    <!-- Main interactive stack + details -->
    <div
      v-else
      class="recent-body"
      role="button"
      tabindex="0"
      @click="$emit('open', activeBook)"
      @keydown.enter="$emit('open', activeBook)"
      @touchstart.passive="onTouchStart"
      @touchend.passive="onTouchEnd"
    >
      <!-- Stacked 3D angled covers (replicates RecentBookStack) -->
      <div class="cover-stack" aria-hidden="true">
        <div
          v-for="layer in stackedBackLayers"
          :key="layer.book.bookUrl"
          class="stack-layer back"
          :style="layer.style"
        >
          <BookCover
            :name="layer.book.name"
            :author="layer.book.author"
            :cover-url="layer.book.coverUrl"
            compact
          />
        </div>

        <Transition name="cover-flip" mode="out-in">
          <div :key="activeBook.bookUrl" class="stack-layer front">
            <BookCover
              :name="activeBook.name"
              :author="activeBook.author"
              :cover-url="activeBook.coverUrl"
              compact
            />
          </div>
        </Transition>
      </div>

      <!-- Right book details -->
      <Transition name="details-fade" mode="out-in">
        <div :key="activeBook.bookUrl" class="recent-details">
          <div class="book-title">{{ activeBook.name }}</div>
          <div class="book-author">
            {{ activeBook.author || '佚名' }}
            <span v-if="activeBook.originName" class="sep">·</span>
            <span v-if="activeBook.originName" class="origin-hint">{{ originLabel(activeBook) }}</span>
          </div>
          <div class="book-chapter">
            {{ activeBook.durChapterTitle || `第 ${(activeBook.durChapterIndex || 0) + 1} 章` }}
          </div>
          <div class="progress-row">
            <div class="progress-track">
              <div
                class="progress-fill"
                :style="{
                  width: `${Math.round(activeBook.progress * 100)}%`,
                  background: activeAccentHex || 'var(--md-primary)',
                }"
              />
            </div>
            <span class="progress-pct">{{ Math.round(activeBook.progress * 100) }}%</span>
          </div>
        </div>
      </Transition>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight } from 'lucide-vue-next'
import BookCover from '@/components/BookCover.vue'
import { api } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { HomeRecentBook } from '@/types'
import { extractDominantHex } from '@/utils/monetColor'

const props = defineProps<{
  books: HomeRecentBook[]
}>()

defineEmits<{
  (e: 'open', book: HomeRecentBook): void
}>()

const app = useAppStore()
const currentIndex = ref(0)
const coverColors = reactive<Record<string, string>>({})

watch(
  () => props.books,
  list => {
    if (currentIndex.value >= list.length) currentIndex.value = 0
    for (const b of list.slice(0, 6)) {
      if (b.coverUrl && !coverColors[b.bookUrl]) {
        extractDominantHex(api.getProxyCoverUrl(b.coverUrl)).then(hex => {
          if (hex) coverColors[b.bookUrl] = hex
        })
      }
    }
  },
  { immediate: true },
)

const activeBook = computed(() => props.books[currentIndex.value] || null)
const activeAccentHex = computed(() =>
  activeBook.value ? coverColors[activeBook.value.bookUrl] || null : null,
)

const activeGlowRgba = computed(() => {
  const hex = activeAccentHex.value || app.seedHex || '#2f5d50'
  const clean = hex.replace('#', '')
  const r = parseInt(clean.slice(0, 2), 16) || 47
  const g = parseInt(clean.slice(2, 4), 16) || 93
  const b = parseInt(clean.slice(4, 6), 16) || 80
  const alpha = app.darkMode ? 0.22 : 0.14
  return `rgba(${r}, ${g}, ${b}, ${alpha})`
})

const stackedBackLayers = computed(() => {
  const layers: { book: HomeRecentBook; style: Record<string, string | number> }[] = []
  for (let depth = 2; depth >= 1; depth--) {
    const idx = currentIndex.value + depth
    const b = props.books[idx]
    if (!b) continue
    layers.push({
      book: b,
      style: {
        transform: `translate(${depth * 10}px, ${depth * 4}px) rotate(${-3 + depth * 4.5}deg)`,
        opacity: depth === 1 ? 0.84 : 0.56,
        zIndex: 3 - depth,
      },
    })
  }
  return layers
})

function prev() {
  if (currentIndex.value > 0) currentIndex.value -= 1
}

function next() {
  if (currentIndex.value < props.books.length - 1) currentIndex.value += 1
}

let touchStartX = 0
function onTouchStart(e: TouchEvent) {
  touchStartX = e.touches[0]?.clientX || 0
}
function onTouchEnd(e: TouchEvent) {
  const dx = (e.changedTouches[0]?.clientX || 0) - touchStartX
  if (dx < -40) next()
  else if (dx > 40) prev()
}

function originLabel(b: HomeRecentBook): string {
  if (b.origin?.startsWith('webDav::')) return '云端书库'
  if (b.origin === 'loc_book') return '本地书籍'
  return b.originName
}
</script>

<style scoped>
.recent-card {
  position: relative;
  overflow: hidden;
  border-radius: 22px;
  background: var(--md-surface-container-low);
  border: 1px solid var(--md-outline-variant);
  padding: 16px 18px 18px;
}

.cover-glow {
  pointer-events: none;
  position: absolute;
  inset: 0;
  transition: background 320ms var(--ease-standard);
}

.card-top {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.card-heading {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
}

.pager-controls {
  display: flex;
  align-items: center;
  gap: 10px;
}

.pill-dots {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.pill-dot {
  width: 6px;
  height: 5px;
  padding: 0;
  border-radius: 999px;
  border: none;
  background: color-mix(in srgb, var(--md-on-surface-variant) 28%, transparent);
  transition: width 220ms var(--ease-standard), background-color 220ms var(--ease-standard);
}

.pill-dot.active {
  width: 16px;
  background: var(--md-primary);
}

.arrow-pair {
  display: inline-flex;
  gap: 4px;
}

.mini-arrow {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.mini-arrow:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.empty-recent {
  position: relative;
  z-index: 2;
  min-height: 112px;
  display: flex;
  align-items: center;
  justify-content: center;
  text-align: center;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
}

.recent-body {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 18px;
  min-height: 112px;
  cursor: pointer;
  padding: 4px 2px;
  border-radius: 14px;
}

.cover-stack {
  position: relative;
  width: 82px;
  height: 106px;
  flex-shrink: 0;
  perspective: 600px;
}

.stack-layer {
  position: absolute;
  left: 4px;
  top: 4px;
  width: 66px;
  border-radius: 6px;
  transition: transform 280ms var(--ease-standard), opacity 280ms var(--ease-standard);
}

.stack-layer.front {
  z-index: 5;
  transform: rotate(-3deg);
  filter: drop-shadow(0 6px 14px rgba(0, 0, 0, 0.18));
}

.recent-body:hover .stack-layer.front {
  transform: rotate(-1deg) translateY(-2px);
}

.recent-details {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.book-title {
  font-family: 'LXGW WenKai Screen', 'Source Han Serif SC', serif;
  font-size: 16.5px;
  font-weight: 600;
  line-height: 1.3;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.book-author {
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
  display: flex;
  align-items: center;
  gap: 5px;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.origin-hint {
  opacity: 0.85;
}

.book-chapter {
  font-size: 13px;
  color: var(--md-on-surface-variant);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.progress-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 2px;
}

.progress-track {
  flex: 1;
  height: 4px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--md-on-surface) 11%, transparent);
  overflow: hidden;
}

.progress-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 300ms var(--ease-standard), background-color 300ms var(--ease-standard);
}

.progress-pct {
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: var(--md-on-surface-variant);
  min-width: 34px;
  text-align: right;
}

.cover-flip-enter-active,
.cover-flip-leave-active {
  transition: transform 240ms var(--ease-standard), opacity 220ms var(--ease-standard);
}
.cover-flip-enter-from {
  opacity: 0;
  transform: rotate(-10deg) translateY(8px) scale(0.92);
}
.cover-flip-leave-to {
  opacity: 0;
  transform: rotate(6deg) translateY(-6px) scale(1.04);
}

.details-fade-enter-active,
.details-fade-leave-active {
  transition: opacity 180ms var(--ease-standard), transform 180ms var(--ease-standard);
}
.details-fade-enter-from {
  opacity: 0;
  transform: translateX(6px);
}
.details-fade-leave-to {
  opacity: 0;
  transform: translateX(-6px);
}
</style>
