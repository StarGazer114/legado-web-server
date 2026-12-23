<template>
  <div class="cover-box" :class="{ 'is-compact': compact }">
    <img
      v-if="resolvedSrc && !failed"
      :src="resolvedSrc"
      :alt="name"
      loading="lazy"
      decoding="async"
      class="cover-img"
      @error="failed = true"
    />
    <div
      v-else
      class="cover-typo"
      :style="{
        background: palette.bg,
        color: palette.text,
        borderColor: palette.border,
      }"
    >
      <div class="cover-spine" />
      <div class="cover-frame" :style="{ borderColor: palette.accent }">
        <span class="cover-title">{{ name || '无题' }}</span>
        <span v-if="author && !compact" class="cover-author" :style="{ color: palette.accent }">
          {{ author }}
        </span>
      </div>
    </div>
    <div class="cover-sheen" />
    <span v-if="unreadCount && unreadCount > 0 && !compact" class="unread-badge">
      {{ unreadCount > 99 ? '99+' : unreadCount }}
    </span>
    <div v-if="progressPercent !== undefined && !compact" class="progress-track">
      <div class="progress-fill" :style="{ width: `${progressPercent}%` }" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { api } from '@/api/client'
import { getCachedAssetUrl, peekCachedAssetUrl } from '@/utils/assetCache'
import { getLiteraryCoverStyle } from '@/utils/coverPalette'

const props = defineProps<{
  name: string
  author?: string
  coverUrl?: string
  sourceOrigin?: string
  unreadCount?: number
  progressPercent?: number
  compact?: boolean
}>()

const proxiedUrl = computed(() =>
  props.coverUrl ? api.getProxyCoverUrl(props.coverUrl, props.sourceOrigin) : '',
)
const resolvedSrc = ref<string>(proxiedUrl.value ? peekCachedAssetUrl('cover', proxiedUrl.value) || '' : '')
const failed = ref(false)

let activeLoadSeq = 0
watch(
  proxiedUrl,
  async url => {
    const seq = ++activeLoadSeq
    failed.value = false
    if (!url) {
      resolvedSrc.value = ''
      return
    }
    const instant = peekCachedAssetUrl('cover', url)
    if (instant) {
      resolvedSrc.value = instant
      return
    }
    const cached = await getCachedAssetUrl('cover', url)
    if (seq !== activeLoadSeq) return
    if (cached) {
      resolvedSrc.value = cached
    } else {
      resolvedSrc.value = ''
      failed.value = true
    }
  },
  { immediate: true },
)

const palette = computed(() => getLiteraryCoverStyle(`${props.name}|${props.author || ''}`))
</script>

<style scoped>
.cover-box {
  position: relative;
  width: 100%;
  aspect-ratio: 2 / 3;
  border-radius: 10px;
  overflow: hidden;
  background: var(--md-surface-container);
  box-shadow:
    0 2px 6px rgba(0, 0, 0, 0.08),
    inset 0 0 0 1px rgba(0, 0, 0, 0.05);
}

.cover-box.is-compact {
  border-radius: 7px;
}

.cover-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.cover-typo {
  width: 100%;
  height: 100%;
  padding: 12% 10%;
  display: flex;
  align-items: stretch;
  justify-content: center;
  position: relative;
}

.cover-spine {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  width: 9%;
  background: linear-gradient(90deg, rgba(0, 0, 0, 0.24), rgba(255, 255, 255, 0.08) 55%, transparent);
}

.cover-frame {
  flex: 1;
  border: 1px solid;
  border-radius: 4px;
  padding: 10% 8%;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  opacity: 0.92;
}

.cover-title {
  font-family: 'LXGW WenKai Screen', 'Source Han Serif SC', 'Songti SC', serif;
  font-size: clamp(12px, 1.25vw, 17px);
  font-weight: 600;
  line-height: 1.35;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

.cover-box.is-compact .cover-title {
  font-size: 11px;
  -webkit-line-clamp: 2;
}

.cover-author {
  font-size: 11px;
  opacity: 0.85;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cover-sheen {
  pointer-events: none;
  position: absolute;
  inset: 0;
  background: linear-gradient(90deg, rgba(255, 255, 255, 0.16) 0%, rgba(0, 0, 0, 0.06) 4%, transparent 10%);
}

.unread-badge {
  position: absolute;
  top: 7px;
  right: 7px;
  padding: 2px 7px;
  border-radius: 999px;
  background: var(--md-primary);
  color: var(--md-on-primary);
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.01em;
}

.progress-track {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 3px;
  background: rgba(0, 0, 0, 0.22);
}

.progress-fill {
  height: 100%;
  background: var(--md-primary);
  transition: width 260ms var(--ease-standard);
}
</style>
