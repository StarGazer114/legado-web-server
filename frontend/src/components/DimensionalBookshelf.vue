<template>
  <section
    v-if="books.length > 0"
    ref="rootRef"
    class="dim-shelf-root"
    :class="{ 'is-dark': app.darkMode }"
    aria-label="立体书架"
  >
    <!-- Interactive 3D Isometric Bookshelf Stage (1:1 port of DimensionalShelfScene.kt) -->
    <div
      ref="stageRef"
      class="dim-stage"
      :style="{ height: `${dims.sceneHeight}px` }"
      @pointerdown="onPointerDown"
      @pointermove="onPointerMove"
      @pointerup="onPointerUp"
      @pointercancel="onPointerUp"
      @wheel="onWheel"
    >
      <!-- Ambient soft spotlight radial beam behind active volume -->
      <div
        class="stage-beam"
        :style="{
          left: `${viewportWidth / 2}px`,
          top: `${dims.sceneHeight - dims.floor - dims.bodyHeight * 0.42}px`,
          width: `${dims.coverWidth * 3.7}px`,
          height: `${dims.coverWidth * 3.7}px`,
        }"
        aria-hidden="true"
      />

      <!-- Elliptical floor contact shadows (drawn behind all volumes) -->
      <div
        v-for="item in renderedSlots"
        :key="`sh-${item.slot}`"
        class="volume-shadow"
        :style="item.shadowStyle"
        aria-hidden="true"
      />

      <!-- Standing 3D Isometric Book Volumes & Ornamental Loop Dividers -->
      <div
        v-for="item in renderedSlots"
        :key="`vol-${item.slot}`"
        class="shelf-volume"
        :class="{
          'is-divider': item.isDivider,
          'is-focused': !item.isDivider && item.slot === selectedSlot,
        }"
        :style="item.volumeStyle"
        role="button"
        :tabindex="item.isDivider ? -1 : 0"
        :aria-label="item.book ? item.book.name : undefined"
        @click="onSlotClick(item)"
        @keydown.enter="onSlotClick(item)"
      >
        <!-- Top paper edge face (SVG polygon with gradient) -->
        <svg
          class="vol-svg-under"
          :width="dims.volumeWidth"
          :height="dims.volumeHeight"
          :viewBox="`0 0 ${dims.volumeWidth} ${dims.volumeHeight}`"
          aria-hidden="true"
        >
          <defs>
            <linearGradient :id="`paper-${uid}-${item.slot}`" x1="0%" y1="100%" x2="100%" y2="0%">
              <stop offset="0%" stop-color="var(--shelf-paper-start)" />
              <stop offset="100%" stop-color="var(--shelf-paper-end)" />
            </linearGradient>
          </defs>
          <polygon
            :points="`0,${dims.rise} ${dims.coverRun},0 ${dims.volumeWidth},${dims.spineTilt} ${dims.spineWidth},${dims.rise + dims.spineTilt}`"
            :fill="`url(#paper-${uid}-${item.slot})`"
          />
        </svg>

        <!-- Left Spine Face (matrix(1, 0.065, 0, 1, 0, 0)) -->
        <div
          class="vol-spine"
          :style="{
            left: '0px',
            top: `${dims.rise}px`,
            width: `${dims.spineWidth}px`,
            height: `${dims.bodyHeight}px`,
            transform: `matrix(1, ${SPINE_SHEAR}, 0, 1, 0, 0)`,
          }"
        >
          <!-- Ornamental divider diamond/circle pattern -->
          <svg
            v-if="item.isDivider"
            class="divider-svg"
            :width="dims.spineWidth"
            :height="dims.bodyHeight"
            :viewBox="`0 0 ${dims.spineWidth} ${dims.bodyHeight}`"
            aria-hidden="true"
          >
            <g class="divider-strokes">
              <template v-for="(shape, sIdx) in dividerSpineShapes" :key="sIdx">
                <polygon v-if="shape.kind === 'diamond'" :points="shape.points" />
                <circle v-else :cx="shape.cx" :cy="shape.cy" :r="shape.r" />
              </template>
            </g>
          </svg>

          <!-- Real book spine: ordinal + upright CJK title + cloth foot rule + Monet dot -->
          <template v-else-if="item.book">
            <span class="spine-ordinal">{{ item.ordinal }}</span>
            <div
              class="spine-title"
              :class="{ 'is-latin': !isCjk(item.book.name) }"
              :style="{ fontSize: `${spineFontSize}px` }"
            >
              <template v-if="isCjk(item.book.name)">
                <span
                  v-for="(ch, cIdx) in spineChars(item.book.name)"
                  :key="cIdx"
                  class="spine-glyph"
                >{{ ch }}</span>
              </template>
              <span v-else class="spine-latin-text">{{ item.book.name }}</span>
            </div>
            <div class="spine-foot-rule" />
            <span
              class="spine-dot"
              :style="{ background: item.accentColor || 'var(--shelf-dot-fallback)' }"
            />
          </template>
        </div>

        <!-- Right Front Cover Face (matrix(0.66, -0.28, 0, 1, 0, 0)) -->
        <div
          class="vol-cover-frame"
          :style="{
            left: `${dims.spineWidth}px`,
            top: `${dims.rise + dims.spineTilt}px`,
            width: `${dims.coverWidth}px`,
            height: `${dims.bodyHeight}px`,
            transform: `matrix(${COVER_PROJECTION}, ${COVER_SHEAR}, 0, 1, 0, 0)`,
          }"
        >
          <div v-if="item.isDivider" class="divider-cover-inner">
            <svg
              class="divider-svg"
              :width="Math.max(1, dims.coverWidth - 16)"
              :height="Math.max(1, dims.bodyHeight - 28)"
              :viewBox="`0 0 ${Math.max(1, dims.coverWidth - 16)} ${Math.max(1, dims.bodyHeight - 28)}`"
              aria-hidden="true"
            >
              <g class="divider-strokes">
                <template v-for="(shape, sIdx) in dividerCoverShapes" :key="sIdx">
                  <polygon v-if="shape.kind === 'diamond'" :points="shape.points" />
                  <circle v-else :cx="shape.cx" :cy="shape.cy" :r="shape.r" />
                </template>
              </g>
            </svg>
          </div>

          <div v-else-if="item.book" class="cover-inset">
            <BookCover
              :name="item.book.name"
              :author="item.book.author"
              :cover-url="item.book.coverUrl"
              compact
            />
          </div>
        </div>

        <!-- Crisp 3D Volume Outline, Binding Seam & Specular Rim Highlights -->
        <svg
          class="vol-svg-over"
          :width="dims.volumeWidth"
          :height="dims.volumeHeight"
          :viewBox="`0 0 ${dims.volumeWidth} ${dims.volumeHeight}`"
          aria-hidden="true"
        >
          <polygon
            :points="`0,${dims.rise} ${dims.coverRun},0 ${dims.volumeWidth},${dims.spineTilt} ${dims.volumeWidth},${dims.bodyHeight + dims.spineTilt} ${dims.spineWidth},${dims.volumeHeight} 0,${dims.rise + dims.bodyHeight}`"
            fill="none"
            class="vol-outline"
          />
          <line
            :x1="dims.spineWidth"
            :y1="dims.rise + dims.spineTilt"
            :x2="dims.spineWidth"
            :y2="dims.volumeHeight"
            class="vol-seam"
          />
          <line
            :x1="dims.spineWidth"
            :y1="dims.rise + dims.spineTilt"
            :x2="dims.volumeWidth"
            :y2="dims.spineTilt"
            class="vol-top-seam"
          />
          <!-- Upper edge & outer spine specular rim light -->
          <line
            x1="0"
            :y1="dims.rise"
            :x2="dims.coverRun"
            y2="0"
            class="vol-rim"
            :style="{ opacity: item.topRimAlpha }"
          />
          <line
            x1="0"
            :y1="dims.rise"
            x2="0"
            :y2="dims.rise + dims.bodyHeight"
            class="vol-rim"
            :style="{ opacity: item.sideRimAlpha }"
          />
        </svg>
      </div>
    </div>

    <!-- Footer Selection Details (1:1 match to ShelfSelectionDetails in DimensionalBookshelf.kt) -->
    <div v-if="selectedBook" class="shelf-details">
      <div class="details-text" @click="$emit('open', selectedBook)">
        <Transition name="caption-swap" mode="out-in">
          <div :key="selectedBook.bookUrl" class="details-title">
            {{ selectedBook.name }}
          </div>
        </Transition>
        <Transition name="caption-swap" mode="out-in">
          <div :key="`a-${selectedBook.bookUrl}`" class="details-author">
            {{ selectedBook.author || '佚名' }}
          </div>
        </Transition>
      </div>

      <div v-if="books.length > 1" class="shelf-counter-pill" role="group" aria-label="切换立体书架书籍">
        <button class="counter-btn" aria-label="上一本" @click="stepSelection(-1)">
          <ChevronLeft :size="18" :stroke-width="1.9" />
        </button>
        <span class="counter-text">
          {{ padTwo(selectedIndex + 1) }} / {{ padTwo(books.length) }}
        </span>
        <button class="counter-btn" aria-label="下一本" @click="stepSelection(1)">
          <ChevronRight :size="18" :stroke-width="1.9" />
        </button>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight } from 'lucide-vue-next'
import BookCover from '@/components/BookCover.vue'
import { api } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { HomeRecentBook } from '@/types'
import { extractDominantHex } from '@/utils/monetColor'

const props = defineProps<{
  books: HomeRecentBook[]
}>()

const emit = defineEmits<{
  (e: 'open', book: HomeRecentBook): void
}>()

const app = useAppStore()
const uid = Math.random().toString(36).slice(2, 7)

// Exact geometry constants from legado-with-MD3 DimensionalShelfScene.kt
const COVER_PROJECTION = 0.66
const COVER_SHEAR = -0.28
const SPINE_SHEAR = 0.065
const SPINE_GAP = 8
const FOCUS_AIR_LEFT = 6
const FOCUS_COVER_OVERLAP = 18
const ADJACENT_LIFT_FRACTION = 0.28
const RAIL_REFERENCE_SPAN = 7
const RAIL_TILT = 1.5
const RAIL_CURVATURE = 0.5

const rootRef = ref<HTMLElement>()
const stageRef = ref<HTMLElement>()
const viewportWidth = ref(390)
const position = ref(0) // continuous slot position (can be negative or > books.length for infinite looping)
const coverAccents = reactive<Record<string, string>>({})

let resizeObserver: ResizeObserver | null = null
let animRaf: number | null = null

function mod(n: number, m: number): number {
  return ((n % m) + m) % m
}

function smoothStep(value: number): number {
  const t = Math.min(1, Math.max(0, value))
  return t * t * (3 - 2 * t)
}

function nearestBookSlot(pos: number, bookCount: number): number {
  if (bookCount <= 1) return 0
  const slot = Math.round(pos)
  if (mod(slot, bookCount + 1) !== bookCount) return slot
  return pos < slot ? slot - 1 : slot + 1
}

function padTwo(n: number): string {
  return String(n).padStart(2, '0')
}

function isCjk(text: string): boolean {
  return /[\u3040-\u30ff\u3400-\u9fff\uac00-\ud7af]/.test(text)
}

const dims = computed(() => {
  const vw = Math.max(300, viewportWidth.value)
  const coverWidth = Math.max(88, Math.round(Math.min(vw * 0.30, 116)))
  const spineWidth = Math.max(15, Math.round(coverWidth * 0.145))
  const bodyHeight = Math.round(coverWidth * 1.60)
  const pitch = spineWidth + SPINE_GAP
  const coverRun = coverWidth * COVER_PROJECTION
  const rise = Math.round(coverWidth * -COVER_SHEAR)
  const spineTilt = Math.round(spineWidth * SPINE_SHEAR)
  const pull = coverRun * 0.37
  const leftSpace = Math.max(FOCUS_AIR_LEFT + pull + spineWidth - pitch, pitch * 0.34)
  const rightSpace = Math.max(spineWidth + coverRun - FOCUS_COVER_OVERLAP - pitch - pull, pitch * 0.34)
  const lift = bodyHeight * 0.28
  const volumeWidth = Math.round(spineWidth + coverRun)
  const volumeHeight = rise + spineTilt + bodyHeight
  const top = 10
  const floor = 12
  const center = (vw - volumeWidth) / 2 + pull
  const leftReach = Math.max(0, (center - leftSpace + volumeWidth) / pitch)
  const rightReach = Math.max(0, (vw - center - rightSpace) / pitch)
  const railScale = RAIL_REFERENCE_SPAN / Math.max(RAIL_REFERENCE_SPAN, rightReach)

  const railOffset = (dist: number) => {
    const step = dist * railScale
    return step * (RAIL_TILT + step * RAIL_CURVATURE)
  }

  const edgeDrop = Math.max(railOffset(-leftReach), railOffset(rightReach), 0)
  const sceneHeight = Math.round(volumeHeight + top + lift + edgeDrop + floor)
  const shadowAngle = (Math.atan2(-rise, coverRun) * 180) / Math.PI

  return {
    vw,
    coverWidth,
    spineWidth,
    bodyHeight,
    pitch,
    coverRun,
    rise,
    spineTilt,
    pull,
    leftSpace,
    rightSpace,
    lift,
    volumeWidth,
    volumeHeight,
    top,
    floor,
    center,
    leftReach,
    rightReach,
    railOffset,
    sceneHeight,
    shadowAngle,
  }
})

const spineFontSize = computed(() =>
  Math.max(8, Math.min(9.5, dims.value.spineWidth * 0.55)),
)

const maxSpineChars = computed(() => {
  const usable = Math.max(24, dims.value.bodyHeight - 44)
  return Math.max(3, Math.floor(usable / (spineFontSize.value + 2.2)))
})

function spineChars(title: string): string[] {
  const chars = Array.from(title.trim().replace(/\s+/g, ' '))
  const limit = maxSpineChars.value
  if (chars.length <= limit) return chars
  return [...chars.slice(0, Math.max(1, limit - 1)), '…']
}

// Ornamental alternating diamond/circle pattern (replicates dividerPattern)
interface PatternShape {
  kind: 'diamond' | 'circle'
  points?: string
  cx?: number
  cy?: number
  r?: number
}

function buildDividerPattern(w: number, h: number, cellSize: number, padY = 0): PatternShape[] {
  const innerH = Math.max(1, h - padY * 2)
  const cols = Math.max(1, Math.floor(w / cellSize))
  const rows = Math.max(1, Math.floor(innerH / cellSize))
  const hw = Math.min(cellSize * 0.22, w * 0.26)
  const hh = cellSize * 0.30
  const list: PatternShape[] = []
  for (let r = 0; r < rows; r++) {
    const y = h / 2 + (r - (rows - 1) / 2) * cellSize
    for (let c = 0; c < cols; c++) {
      const x = w / 2 + (c - (cols - 1) / 2) * cellSize
      if ((r + c) % 2 === 0) {
        list.push({
          kind: 'diamond',
          points: `${x},${y - hh} ${x + hw},${y} ${x},${y + hh} ${x - hw},${y}`,
        })
      } else {
        list.push({ kind: 'circle', cx: x, cy: y, r: hw })
      }
    }
  }
  return list
}

const dividerSpineShapes = computed(() =>
  buildDividerPattern(dims.value.spineWidth, dims.value.bodyHeight, 15, 18),
)

const dividerCoverShapes = computed(() =>
  buildDividerPattern(
    Math.max(1, dims.value.coverWidth - 16),
    Math.max(1, dims.value.bodyHeight - 28),
    22,
    0,
  ),
)

const selectedSlot = computed(() => nearestBookSlot(position.value, props.books.length))
const selectedIndex = computed(() =>
  props.books.length <= 1 ? 0 : mod(selectedSlot.value, props.books.length + 1),
)
const selectedBook = computed(() => props.books[selectedIndex.value] || props.books[0] || null)

interface RenderedSlotItem {
  slot: number
  bookIndex: number
  isDivider: boolean
  book: HomeRecentBook | null
  ordinal: string
  accentColor: string | null
  topRimAlpha: number
  sideRimAlpha: number
  volumeStyle: Record<string, string | number>
  shadowStyle: Record<string, string | number>
}

const renderedSlots = computed<RenderedSlotItem[]>(() => {
  const count = props.books.length
  if (count === 0) return []
  const d = dims.value
  const focus = position.value
  const period = count + 1
  const minSlot = count === 1 ? 0 : Math.floor(focus - d.leftReach) - 1
  const maxSlot = count === 1 ? 0 : Math.ceil(focus + d.rightReach) + 1
  const dark = app.darkMode
  const items: RenderedSlotItem[] = []

  for (let slot = minSlot; slot <= maxSlot; slot++) {
    const idx = count === 1 ? 0 : mod(slot, period)
    const isDivider = count > 1 && idx === count
    const book = isDivider ? null : props.books[idx] || null
    const distance = slot - focus
    const fromFocus = Math.abs(distance)

    const focusedLift = smoothStep((0.88 - fromFocus) / 0.88)
    const adjacentLift = smoothStep(1 - Math.abs(fromFocus - 1)) * ADJACENT_LIFT_FRACTION
    const liftFrac = isDivider ? 0 : focusedLift + adjacentLift

    const spread = (distance < 0 ? -d.leftSpace : d.rightSpace) * smoothStep(fromFocus)
    const pullWeight = isDivider ? 0 : smoothStep((1 - fromFocus) / 0.88)
    const x = d.center + distance * d.pitch + spread - d.pull * pullWeight
    const seatY = d.top + d.lift + d.railOffset(distance)
    const y = seatY - d.lift * liftFrac

    const focusGlow = isDivider ? 0 : smoothStep(1 - fromFocus)
    const topRimAlpha = dark ? 0.17 + focusGlow * 0.16 : 0.56 + focusGlow * 0.24
    const sideRimAlpha = dark ? 0.10 + focusGlow * 0.14 : 0.34 + focusGlow * 0.22

    // Floor contact shadow geometry
    const floating = smoothStep((2 * liftFrac) / ADJACENT_LIFT_FRACTION)
    const focusWeight = smoothStep(1 - fromFocus)
    const floatingOpacity = 0.18 + 0.30 * focusWeight
    const shadowOpacity = 1 - floating * (1 - floatingOpacity)
    const shadowW = d.volumeWidth * (1.12 + 0.18 * liftFrac)
    const shadowH = (3.5 + 8 * liftFrac) * 2
    const shadowCx = x + d.volumeWidth * 0.47
    const shadowCy = seatY + d.volumeHeight - d.rise * 0.48 + 1

    const clipPolygon = `polygon(0px ${d.rise}px, ${d.coverRun}px 0px, ${d.volumeWidth}px ${d.spineTilt}px, ${d.volumeWidth}px ${d.bodyHeight + d.spineTilt}px, ${d.spineWidth}px ${d.volumeHeight}px, 0px ${d.rise + d.bodyHeight}px)`

    items.push({
      slot,
      bookIndex: idx,
      isDivider,
      book,
      ordinal: book ? padTwo(idx + 1) : '',
      accentColor: book ? coverAccents[book.bookUrl] || null : null,
      topRimAlpha,
      sideRimAlpha,
      volumeStyle: {
        width: `${d.volumeWidth}px`,
        height: `${d.volumeHeight}px`,
        transform: `translate3d(${x.toFixed(1)}px, ${y.toFixed(1)}px, 0)`,
        clipPath: clipPolygon,
        zIndex: slot - minSlot + 2,
      },
      shadowStyle: {
        width: `${shadowW.toFixed(1)}px`,
        height: `${shadowH.toFixed(1)}px`,
        left: `${(shadowCx - shadowW / 2).toFixed(1)}px`,
        top: `${(shadowCy - shadowH / 2).toFixed(1)}px`,
        transform: `rotate(${d.shadowAngle.toFixed(2)}deg)`,
        opacity: shadowOpacity.toFixed(3),
      },
    })
  }
  return items
})

// Smooth cubic ease-out animation to a target slot
function animateToSlot(targetSlot: number, durationMs = 300) {
  if (animRaf !== null) {
    cancelAnimationFrame(animRaf)
    animRaf = null
  }
  const start = position.value
  const delta = targetSlot - start
  if (Math.abs(delta) < 0.001) {
    position.value = targetSlot
    return
  }
  const t0 = performance.now()
  const tick = (now: number) => {
    const p = Math.min(1, (now - t0) / durationMs)
    const eased = 1 - Math.pow(1 - p, 3)
    position.value = start + delta * eased
    if (p < 1) {
      animRaf = requestAnimationFrame(tick)
    } else {
      position.value = targetSlot
      animRaf = null
    }
  }
  animRaf = requestAnimationFrame(tick)
}

function stepSelection(step: number) {
  const count = props.books.length
  if (count <= 1) return
  const base = nearestBookSlot(position.value, count)
  let target = base + step
  if (mod(target, count + 1) === count) {
    target += step
  }
  animateToSlot(target, 320)
}

// Pointer drag + inertial snap (mirrors ShelfFlingBehavior)
let dragging = false
let draggedDistance = 0
let dragStartX = 0
let dragStartPos = 0
let lastPointerX = 0
let lastPointerTime = 0
let pointerVelocityPxPerSec = 0

function onPointerDown(e: PointerEvent) {
  if (props.books.length <= 1) return
  if (animRaf !== null) {
    cancelAnimationFrame(animRaf)
    animRaf = null
  }
  dragging = true
  draggedDistance = 0
  dragStartX = e.clientX
  dragStartPos = position.value
  lastPointerX = e.clientX
  lastPointerTime = performance.now()
  pointerVelocityPxPerSec = 0
  stageRef.value?.setPointerCapture?.(e.pointerId)
}

function onPointerMove(e: PointerEvent) {
  if (!dragging) return
  const dragStep = dims.value.pitch * 1.8
  const dx = e.clientX - dragStartX
  draggedDistance = Math.max(draggedDistance, Math.abs(dx))
  position.value = dragStartPos - dx / dragStep

  const now = performance.now()
  const dt = Math.max(8, now - lastPointerTime)
  pointerVelocityPxPerSec = ((lastPointerX - e.clientX) / dt) * 1000
  lastPointerX = e.clientX
  lastPointerTime = now
}

function onPointerUp(e: PointerEvent) {
  if (!dragging) return
  dragging = false
  stageRef.value?.releasePointerCapture?.(e.pointerId)

  const dragStep = dims.value.pitch * 1.8
  const carrySlots =
    Math.abs(pointerVelocityPxPerSec) > 120
      ? Math.max(-3.5, Math.min(3.5, (pointerVelocityPxPerSec * 0.22) / dragStep))
      : 0
  const target = nearestBookSlot(position.value + carrySlots, props.books.length)
  animateToSlot(target, carrySlots !== 0 ? 360 : 260)
}

let wheelTimer: number | undefined
function onWheel(e: WheelEvent) {
  if (props.books.length <= 1) return
  const delta = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : 0
  if (Math.abs(delta) < 1) return
  e.preventDefault()
  const dragStep = dims.value.pitch * 1.8
  position.value += delta / dragStep
  window.clearTimeout(wheelTimer)
  wheelTimer = window.setTimeout(() => {
    animateToSlot(nearestBookSlot(position.value, props.books.length), 240)
  }, 110)
}

function onSlotClick(item: RenderedSlotItem) {
  if (draggedDistance > 8 || item.isDivider || !item.book) return
  if (item.slot === selectedSlot.value) {
    emit('open', item.book)
  } else {
    animateToSlot(item.slot, 300)
  }
}

// Extract Monet cover accent dot colors for every book spine
watch(
  () => props.books,
  list => {
    for (const b of list) {
      if (b.coverUrl && !coverAccents[b.bookUrl]) {
        extractDominantHex(api.getProxyCoverUrl(b.coverUrl)).then(hex => {
          if (hex) coverAccents[b.bookUrl] = hex
        })
      }
    }
  },
  { immediate: true },
)

onMounted(() => {
  const el = rootRef.value
  if (el) {
    viewportWidth.value = el.clientWidth || 390
    resizeObserver = new ResizeObserver(entries => {
      const w = entries[0]?.contentRect.width
      if (w && w > 100) viewportWidth.value = w
    })
    resizeObserver.observe(el)
  }
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  if (animRaf !== null) cancelAnimationFrame(animRaf)
  window.clearTimeout(wheelTimer)
})
</script>

<style scoped>
.dim-shelf-root {
  --shelf-face: color-mix(in srgb, var(--md-surface-container-high) 70%, var(--md-surface));
  --shelf-spine-start: color-mix(in srgb, var(--shelf-face) 94.5%, var(--md-on-surface));
  --shelf-spine-end: color-mix(in srgb, var(--shelf-spine-start) 54%, var(--md-surface));
  --shelf-paper-start: color-mix(in srgb, var(--shelf-face) 18%, #ffffff);
  --shelf-paper-end: color-mix(in srgb, var(--shelf-paper-start) 52%, var(--shelf-face));
  --shelf-pattern-ink: color-mix(in srgb, var(--md-on-surface) 17%, transparent);
  --shelf-dot-fallback: color-mix(in srgb, var(--md-on-surface-variant) 36%, transparent);
  --shelf-rim-color: #ffffff;
  --shelf-shadow-core: rgba(0, 0, 0, 0.26);
  --shelf-shadow-mid: rgba(0, 0, 0, 0.14);
  width: 100%;
  user-select: none;
  -webkit-user-select: none;
}

.dim-shelf-root.is-dark {
  --shelf-paper-start: color-mix(in srgb, var(--shelf-face) 79%, var(--md-on-surface));
  --shelf-paper-end: color-mix(in srgb, var(--shelf-paper-start) 52%, var(--shelf-face));
  --shelf-pattern-ink: color-mix(in srgb, var(--md-on-surface) 23%, transparent);
  --shelf-rim-color: var(--md-on-surface);
  --shelf-shadow-core: rgba(0, 0, 0, 0.64);
  --shelf-shadow-mid: rgba(0, 0, 0, 0.35);
}

.dim-stage {
  position: relative;
  width: 100%;
  overflow: hidden;
  touch-action: pan-y;
  cursor: grab;
}

.dim-stage:active {
  cursor: grabbing;
}

.stage-beam {
  pointer-events: none;
  position: absolute;
  transform: translate(-50%, -50%);
  border-radius: 50%;
  background: radial-gradient(
    circle,
    color-mix(in srgb, var(--md-on-surface) 8%, transparent) 0%,
    color-mix(in srgb, var(--md-on-surface) 2.5%, transparent) 55%,
    transparent 100%
  );
  z-index: 0;
}

.volume-shadow {
  pointer-events: none;
  position: absolute;
  border-radius: 50%;
  background: radial-gradient(
    ellipse at center,
    var(--shelf-shadow-core) 0%,
    var(--shelf-shadow-mid) 42%,
    transparent 100%
  );
  z-index: 1;
}

.shelf-volume {
  position: absolute;
  left: 0;
  top: 0;
  will-change: transform;
  cursor: pointer;
}

.shelf-volume.is-divider {
  cursor: default;
}

.vol-svg-under,
.vol-svg-over {
  position: absolute;
  left: 0;
  top: 0;
  pointer-events: none;
}

.vol-svg-under {
  z-index: 1;
}

.vol-svg-over {
  z-index: 5;
}

.vol-outline {
  stroke: color-mix(in srgb, var(--md-on-surface) 13%, transparent);
  stroke-width: 0.8;
}

.vol-seam {
  stroke: color-mix(in srgb, var(--md-on-surface) 14%, transparent);
  stroke-width: 0.75;
}

.vol-top-seam {
  stroke: color-mix(in srgb, var(--md-on-surface) 10%, transparent);
  stroke-width: 0.7;
}

.vol-rim {
  stroke: var(--shelf-rim-color);
  stroke-width: 0.9;
}

/* Spine face */
.vol-spine {
  box-sizing: border-box;
  position: absolute;
  z-index: 3;
  transform-origin: 0 0;
  background: linear-gradient(90deg, var(--shelf-spine-start), var(--shelf-spine-end));
  display: flex;
  flex-direction: column;
  align-items: center;
  overflow: hidden;
}

.spine-ordinal {
  margin-top: 6px;
  font-size: 7.5px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  color: color-mix(in srgb, var(--md-on-surface-variant) 70%, transparent);
  line-height: 1;
}

.spine-title {
  flex: 1;
  width: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 1.5px;
  padding: 6px 0 24px;
  color: color-mix(in srgb, var(--md-on-surface) 90%, transparent);
  line-height: 1.1;
  font-weight: 500;
}

.spine-glyph {
  display: block;
  text-align: center;
}

.spine-title.is-latin {
  padding: 6px 0 24px;
}

.spine-latin-text {
  writing-mode: vertical-rl;
  max-height: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.spine-foot-rule {
  position: absolute;
  left: 2px;
  right: 2px;
  bottom: 22px;
  height: 1px;
  background: color-mix(in srgb, var(--md-on-surface) 10%, transparent);
}

.spine-dot {
  position: absolute;
  bottom: 7px;
  left: 50%;
  transform: translateX(-50%);
  width: 4.5px;
  height: 4.5px;
  border-radius: 50%;
}

/* Front Cover Face */
.vol-cover-frame {
  box-sizing: border-box;
  position: absolute;
  z-index: 2;
  transform-origin: 0 0;
  background: var(--shelf-face);
  padding: 14px 8px;
  overflow: hidden;
}

.cover-inset {
  width: 100%;
  height: 100%;
  border-radius: 2px;
  overflow: hidden;
}

.cover-inset :deep(.cover-box) {
  width: 100%;
  height: 100%;
  aspect-ratio: auto;
  border-radius: 2px;
  box-shadow: none;
}

.divider-svg {
  display: block;
  width: 100%;
  height: 100%;
}

.divider-strokes {
  fill: none;
  stroke: var(--shelf-pattern-ink);
  stroke-width: 0.85;
}

.divider-cover-inner {
  width: 100%;
  height: 100%;
}

/* Selection details footer (exact match to ShelfSelectionDetails) */
.shelf-details {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 2px 16px 6px;
}

.details-text {
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.details-title {
  font-size: 17px;
  font-weight: 600;
  line-height: 1.35;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.details-author {
  font-size: 13px;
  color: var(--md-on-surface-variant);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.shelf-counter-pill {
  align-self: flex-end;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 44px;
  padding: 0 6px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--md-on-surface) 5%, transparent);
}

.counter-btn {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  border: none;
  background: transparent;
  color: var(--md-on-surface-variant);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 140ms, color 140ms;
}

.counter-btn:hover {
  background: color-mix(in srgb, var(--md-on-surface) 8%, transparent);
  color: var(--md-on-surface);
}

.counter-text {
  min-width: 48px;
  text-align: center;
  font-size: 12.5px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  color: var(--md-on-surface-variant);
}

.caption-swap-enter-active,
.caption-swap-leave-active {
  transition: opacity 160ms var(--ease-standard), transform 160ms var(--ease-standard);
}
.caption-swap-enter-from {
  opacity: 0;
  transform: translateY(4px);
}
.caption-swap-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}
</style>
