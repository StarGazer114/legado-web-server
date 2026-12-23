<template>
  <Teleport to="body">
    <Transition name="sheet-fade">
      <div v-if="book" class="detail-backdrop" @click.self="$emit('close')">
        <div class="detail-sheet surface-card" role="dialog" aria-modal="true" :aria-label="displayBook.name">
          <div class="sheet-handle-row">
            <div class="sheet-handle" />
            <button class="icon-btn close-btn" aria-label="关闭" @click="$emit('close')">
              <X :size="18" />
            </button>
          </div>

          <div class="detail-hero">
            <div class="detail-cover">
              <BookCover
                :name="displayBook.name"
                :author="displayBook.author"
                :cover-url="displayBook.coverUrl || undefined"
                :source-origin="displayBook.origin"
              />
            </div>

            <div class="detail-head-info">
              <h2 class="detail-title">{{ displayBook.name }}</h2>
              <div class="detail-author">
                <User :size="13" />
                <span>{{ displayBook.author || '佚名' }}</span>
              </div>
              <div class="detail-source-row">
                <span class="source-pill">{{ displayBook.originName || '未知书源' }}</span>
                <span v-if="effectiveShelfState === 'IN_SHELF'" class="state-pill in-shelf">
                  <Check :size="12" /> 已在书架
                </span>
                <span v-else-if="effectiveShelfState === 'SAME_NAME_AUTHOR'" class="state-pill same-name">
                  <Shuffle :size="12" /> 书架已有同名书
                </span>
              </div>

              <div v-if="kindTags.length > 0 || displayBook.wordCount" class="tag-row">
                <span v-if="displayBook.wordCount" class="meta-chip">{{ displayBook.wordCount }}</span>
                <span v-for="(tag, idx) in kindTags" :key="idx" class="meta-chip">{{ tag }}</span>
              </div>
            </div>
          </div>

          <div v-if="displayBook.latestChapterTitle" class="latest-row">
            <span class="latest-label">最新</span>
            <span class="latest-val">{{ displayBook.latestChapterTitle }}</span>
          </div>

          <div class="intro-block">
            <div class="intro-head">
              <span>内容简介</span>
              <span v-if="loadingInfo" class="info-loading">
                <Loader2 :size="13" class="spin" /> 正在获取完整详情…
              </span>
              <span v-else-if="infoError" class="info-warn" :title="infoError">
                已显示列表信息
              </span>
            </div>
            <p class="intro-text">
              {{ cleanIntro || '暂无简介' }}
            </p>
          </div>

          <div class="detail-actions">
            <template v-if="effectiveShelfState === 'IN_SHELF'">
              <button class="btn btn-primary action-main" @click="openReader(shelfTargetUrl || displayBook.bookUrl)">
                <BookOpen :size="17" />
                <span>立即阅读</span>
              </button>
            </template>

            <template v-else-if="effectiveShelfState === 'SAME_NAME_AUTHOR'">
              <button
                class="btn btn-outlined action-sub"
                :disabled="saving"
                @click="addToShelf(false)"
              >
                <Plus :size="16" />
                <span>{{ saving ? '加入中…' : '用此源加入' }}</span>
              </button>
              <button class="btn btn-primary action-main" @click="openReader(shelfTargetUrl || displayBook.bookUrl)">
                <BookOpen :size="17" />
                <span>打开书架副本</span>
              </button>
            </template>

            <template v-else>
              <button
                class="btn btn-tonal action-sub"
                :disabled="saving"
                @click="addToShelf(false)"
              >
                <Plus :size="17" />
                <span>{{ saving ? '加入中…' : '加入书架' }}</span>
              </button>
              <button
                class="btn btn-primary action-main"
                :disabled="saving"
                @click="addToShelf(true)"
              >
                <BookOpen :size="17" />
                <span>{{ saving ? '准备中…' : '立即阅读' }}</span>
              </button>
            </template>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { BookOpen, Check, Loader2, Plus, Shuffle, User, X } from 'lucide-vue-next'
import BookCover from '@/components/BookCover.vue'
import { api } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useReaderStore } from '@/stores/reader'
import { useToastStore } from '@/stores/toast'
import type { Book, BookShelfState, ExploreBookItem } from '@/types'

const props = defineProps<{
  book: ExploreBookItem | null
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'added', bookUrl: string): void
}>()

const router = useRouter()
const app = useAppStore()
const reader = useReaderStore()
const toast = useToastStore()

const loadingInfo = ref(false)
const infoError = ref<string | null>(null)
const enrichedBook = ref<Book | null>(null)
const saving = ref(false)

let requestSeq = 0

watch(
  () => props.book,
  async item => {
    const seq = ++requestSeq
    enrichedBook.value = null
    infoError.value = null
    if (!item) {
      loadingInfo.value = false
      return
    }
    loadingInfo.value = true
    try {
      const res = await api.getExploreBookInfo({
        bookUrl: item.bookUrl,
        sourceUrl: item.origin,
        name: item.name,
        author: item.author,
        originName: item.originName,
        coverUrl: item.coverUrl || undefined,
        intro: item.intro || undefined,
        kind: item.kind || undefined,
        wordCount: item.wordCount || undefined,
        latestChapterTitle: item.latestChapterTitle || undefined,
        tocUrl: item.tocUrl || undefined,
        variable: item.variable || undefined,
        type: item.type,
      })
      if (seq !== requestSeq) return
      if (res.isSuccess && res.data?.book) {
        enrichedBook.value = res.data.book
        infoError.value = res.data.infoError || null
      } else {
        infoError.value = res.errorMsg || '详情加载失败'
      }
    } catch {
      if (seq === requestSeq) infoError.value = '网络请求超时'
    } finally {
      if (seq === requestSeq) loadingInfo.value = false
    }
  },
  { immediate: true },
)

const displayBook = computed(() => {
  const b = enrichedBook.value
  const seed = props.book
  return {
    bookUrl: b?.bookUrl || seed?.bookUrl || '',
    tocUrl: b?.tocUrl || seed?.tocUrl || '',
    origin: b?.origin || seed?.origin || '',
    originName: b?.originName || seed?.originName || '',
    name: b?.name || seed?.name || '',
    author: b?.author || seed?.author || '',
    kind: b?.kind || seed?.kind || '',
    coverUrl: b?.coverUrl || seed?.coverUrl || '',
    intro: b?.intro || seed?.intro || '',
    wordCount: b?.wordCount || seed?.wordCount || '',
    latestChapterTitle: b?.latestChapterTitle || seed?.latestChapterTitle || '',
    type: b?.type ?? seed?.type ?? 0,
  }
})

const shelfMatch = computed(() => {
  const url = displayBook.value.bookUrl
  const exact = reader.shelf.find(b => b.bookUrl === url)
  if (exact) return { state: 'IN_SHELF' as BookShelfState, url: exact.bookUrl }
  const same = reader.shelf.find(
    b =>
      b.name.trim() === displayBook.value.name.trim() &&
      b.author.trim() === displayBook.value.author.trim(),
  )
  if (same) return { state: 'SAME_NAME_AUTHOR' as BookShelfState, url: same.bookUrl }
  return { state: 'NOT_IN_SHELF' as BookShelfState, url: null }
})

const effectiveShelfState = computed<BookShelfState>(() => shelfMatch.value.state)
const shelfTargetUrl = computed(() => shelfMatch.value.url)

const kindTags = computed(() => {
  const raw = displayBook.value.kind || ''
  return raw
    .split(/[,，/\s]+/)
    .map(s => s.trim())
    .filter(Boolean)
    .slice(0, 5)
})

const cleanIntro = computed(() => {
  return (displayBook.value.intro || '')
    .replace(/<[^>]+>/g, '')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
})

async function addToShelf(openImmediately: boolean) {
  if (!props.book || saving.value) return
  saving.value = true
  try {
    const payload: Partial<Book> = enrichedBook.value
      ? { ...enrichedBook.value }
      : {
          bookUrl: props.book.bookUrl,
          tocUrl: props.book.tocUrl || '',
          origin: props.book.origin,
          originName: props.book.originName,
          name: props.book.name,
          author: props.book.author,
          kind: props.book.kind || undefined,
          coverUrl: props.book.coverUrl || undefined,
          intro: props.book.intro || undefined,
          wordCount: props.book.wordCount || undefined,
          latestChapterTitle: props.book.latestChapterTitle || undefined,
          type: props.book.type,
        }
    const res = await api.saveBook(payload)
    if (!res.isSuccess) {
      toast.show(res.errorMsg || '加入书架失败', 'error')
      return
    }
    await reader.loadShelf(app.shelfSort)
    emit('added', displayBook.value.bookUrl)
    toast.show(`《${displayBook.value.name}》已加入书架`, 'info')
    if (openImmediately) {
      openReader(displayBook.value.bookUrl)
    }
  } catch (err: any) {
    toast.show(err?.message || '加入书架失败', 'error')
  } finally {
    saving.value = false
  }
}

function openReader(url: string) {
  emit('close')
  router.push({ path: '/read', query: { url } })
}
</script>

<style scoped>
.detail-backdrop {
  position: fixed;
  inset: 0;
  z-index: 140;
  background: rgba(0, 0, 0, 0.52);
  backdrop-filter: blur(4px);
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding: 16px;
}

@media (min-width: 680px) {
  .detail-backdrop {
    align-items: center;
  }
}

.detail-sheet {
  width: min(560px, 100%);
  max-height: 86vh;
  overflow-y: auto;
  border-radius: 26px;
  padding: 12px 20px 22px;
  background: var(--md-surface-elevated);
  border: 1px solid var(--md-outline-variant);
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.28);
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.sheet-handle-row {
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
  min-height: 28px;
}

.sheet-handle {
  width: 38px;
  height: 4px;
  border-radius: 999px;
  background: var(--md-outline-variant);
}

.close-btn {
  position: absolute;
  right: -6px;
  top: -4px;
}

.detail-hero {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}

.detail-cover {
  width: 92px;
  flex-shrink: 0;
}

.detail-head-info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.detail-title {
  margin: 0;
  font-size: 19px;
  font-weight: 700;
  line-height: 1.3;
}

.detail-author {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
}

.detail-source-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  margin-top: 2px;
}

.source-pill {
  font-size: 11.5px;
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--md-surface-container-high);
  color: var(--md-on-surface-variant);
}

.state-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 9px;
  border-radius: 999px;
}

.state-pill.in-shelf {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.state-pill.same-name {
  background: color-mix(in srgb, var(--md-tertiary, #7d5260) 18%, transparent);
  color: var(--md-on-surface);
}

.tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 2px;
}

.meta-chip {
  font-size: 11.5px;
  padding: 2px 8px;
  border-radius: 8px;
  background: var(--md-surface-container);
  color: var(--md-on-surface-variant);
}

.latest-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  border-radius: 14px;
  background: var(--md-surface-container-low);
  font-size: 12.5px;
}

.latest-label {
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 6px;
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  font-weight: 600;
  font-size: 11px;
}

.latest-val {
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.intro-block {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.intro-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  font-weight: 600;
  color: var(--md-on-surface);
}

.info-loading,
.info-warn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11.5px;
  font-weight: 400;
  color: var(--md-on-surface-variant);
}

.intro-text {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--md-on-surface-variant);
  white-space: pre-line;
  max-height: 220px;
  overflow-y: auto;
}

.detail-actions {
  display: flex;
  gap: 10px;
  margin-top: 4px;
}

.action-sub {
  flex: 1;
  height: 44px;
  border-radius: 999px;
}

.action-main {
  flex: 1.35;
  height: 44px;
  border-radius: 999px;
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
