<template>
  <section
    v-if="style !== 'hidden' && books.length > 0"
    class="showcase-shell"
    :class="{ 'is-edge-bleed': style === 'dimensional' || style === 'diagonal' }"
  >
    <!-- Mode 1: Diagonal Cover Wall (replicates legado-with-MD3 DiagonalCoverGrid) -->
    <div v-if="style === 'diagonal'" class="diagonal-frame" aria-label="倾斜封面墙">
      <div class="diagonal-grid">
        <div
          v-for="(col, cIdx) in diagonalColumns"
          :key="cIdx"
          class="diagonal-col"
          :class="{ staggered: cIdx % 2 === 1 }"
        >
          <button
            v-for="(book, rIdx) in col"
            :key="`${cIdx}-${rIdx}-${book.bookUrl}`"
            class="diag-tile"
            :title="book.name"
            @click="$emit('open', book)"
          >
            <BookCover :name="book.name" :author="book.author" :cover-url="book.coverUrl" compact />
          </button>
        </div>
      </div>
      <div class="diagonal-fade-top" aria-hidden="true" />
      <div class="diagonal-fade-bottom" aria-hidden="true" />
    </div>

    <!-- Mode 2: 3D Isometric Dimensional Bookshelf (1:1 port of DimensionalBookshelf.kt) -->
    <DimensionalBookshelf
      v-else-if="style === 'dimensional'"
      :books="books"
      @open="$emit('open', $event)"
    />
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import BookCover from '@/components/BookCover.vue'
import DimensionalBookshelf from '@/components/DimensionalBookshelf.vue'
import type { HomeHeaderStyle, HomeRecentBook } from '@/types'

const props = defineProps<{
  style: HomeHeaderStyle
  books: HomeRecentBook[]
}>()

defineEmits<{
  (e: 'open', book: HomeRecentBook): void
}>()

const diagonalColumns = computed(() => {
  if (props.books.length === 0) return []
  const colCount = 6
  const rowCount = 3
  const cols: HomeRecentBook[][] = []
  for (let c = 0; c < colCount; c++) {
    const col: HomeRecentBook[] = []
    for (let r = 0; r < rowCount; r++) {
      const idx = (c * rowCount + r) % props.books.length
      col.push(props.books[idx])
    }
    cols.push(col)
  }
  return cols
})
</script>

<style scoped>
.showcase-shell {
  width: 100%;
  margin-bottom: 4px;
}

/* Edge-to-edge bleed on mobile/tablet so standing 3D spines flow off both edges like legado-with-MD3 */
@media (max-width: 860px) {
  .showcase-shell.is-edge-bleed {
    width: calc(100% + 32px);
    margin-left: -16px;
    margin-right: -16px;
  }
}

/* Diagonal Cover Wall */
.diagonal-frame {
  position: relative;
  height: clamp(240px, 38vh, 360px);
  border-radius: 18px;
  overflow: hidden;
  background: var(--md-surface);
}

@media (max-width: 860px) {
  .diagonal-frame {
    border-radius: 0;
  }
}

.diagonal-grid {
  position: absolute;
  inset: -44px -36px;
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 3px;
  transform: rotate(-12deg) scale(1.06);
  transform-origin: center center;
}

.diagonal-col {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.diagonal-col.staggered {
  transform: translateY(48px);
}

.diag-tile {
  padding: 0;
  border: none;
  background: transparent;
  border-radius: 2px;
  overflow: hidden;
  transition: transform 200ms var(--ease-standard), filter 200ms var(--ease-standard);
}

.diag-tile :deep(.cover-box) {
  border-radius: 2px;
}

.diag-tile:hover {
  transform: scale(1.04);
  filter: brightness(1.08);
  z-index: 2;
}

.diagonal-fade-top,
.diagonal-fade-bottom {
  pointer-events: none;
  position: absolute;
  left: 0;
  right: 0;
  height: 72px;
  z-index: 4;
}

.diagonal-fade-top {
  top: 0;
  background: linear-gradient(to bottom, var(--md-surface) 0%, transparent 100%);
}

.diagonal-fade-bottom {
  bottom: 0;
  background: linear-gradient(to top, var(--md-surface) 0%, transparent 100%);
}

@media (max-width: 640px) {
  .diagonal-grid {
    grid-template-columns: repeat(4, 1fr);
  }
  .diagonal-col:nth-child(n + 5) {
    display: none;
  }
}
</style>
