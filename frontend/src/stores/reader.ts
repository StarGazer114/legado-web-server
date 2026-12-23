import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api } from '@/api/client'
import {
  DEFAULT_READ_CONFIG,
  type Book,
  type BookChapter,
  type BookGroup,
  type FontInfo,
  type WebReadConfig,
} from '@/types'
import { registerCustomFonts, resolveFontFamily } from '@/utils/fontLoader'

function readLocalJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key)
    return raw ? (JSON.parse(raw) as T) : fallback
  } catch {
    return fallback
  }
}

function writeLocalJson(key: string, val: unknown) {
  try {
    localStorage.setItem(key, JSON.stringify(val))
  } catch {
    // ignore quota errors
  }
}

export const useReaderStore = defineStore('reader', () => {
  // Hydrate immediately from localStorage (SWR) so cold reloads never flash empty
  const shelf = ref<Book[]>(readLocalJson<Book[]>('legado_shelf_cache', []))
  const groups = ref<BookGroup[]>(readLocalJson<BookGroup[]>('legado_groups_cache', []))
  const customFonts = ref<FontInfo[]>(readLocalJson<FontInfo[]>('legado_custom_fonts_cache', []))
  const currentBook = ref<Book | null>(null)
  const catalog = ref<BookChapter[]>([])
  const config = ref<WebReadConfig>({
    ...DEFAULT_READ_CONFIG,
    ...readLocalJson<Partial<WebReadConfig>>('legado_web_read_config', {}),
  })
  const lastShelfFetchAt = ref(0)

  // Immediately register cached fonts & LXGW WenKai on frame 0
  if (customFonts.value.length > 0) {
    void registerCustomFonts(customFonts.value)
  }
  resolveFontFamily(config.value.fontId, config.value.customFontName)

  const activeFontFamily = computed(() =>
    resolveFontFamily(config.value.fontId, config.value.customFontName),
  )

  const isDarkTheme = computed(() => {
    if (config.value.themeId === 'charcoal' || config.value.themeId === 'oled') return true
    if (config.value.themeId === 'custom') {
      const hex = config.value.customPageBg.replace('#', '')
      const r = parseInt(hex.slice(0, 2), 16) || 0
      const g = parseInt(hex.slice(2, 4), 16) || 0
      const b = parseInt(hex.slice(4, 6), 16) || 0
      return (r * 299 + g * 587 + b * 114) / 1000 < 128
    }
    return false
  })

  async function loadShelf(sort = 0, force = false) {
    const now = Date.now()
    if (!force && shelf.value.length > 0 && now - lastShelfFetchAt.value < 15_000) {
      return
    }
    const res = await api.getBookshelf(sort)
    if (res.isSuccess && Array.isArray(res.data)) {
      shelf.value = res.data
      lastShelfFetchAt.value = Date.now()
      writeLocalJson('legado_shelf_cache', res.data)
    }
    const gRes = await api.getBookGroups().catch(() => null)
    if (gRes?.isSuccess && Array.isArray(gRes.data)) {
      groups.value = gRes.data
      writeLocalJson('legado_groups_cache', gRes.data)
    }
  }

  async function loadConfigAndFonts() {
    try {
      const remote = await api.getReadConfig()
      if (remote) {
        config.value = { ...DEFAULT_READ_CONFIG, ...remote }
        writeLocalJson('legado_web_read_config', config.value)
      }
    } catch {
      // ignore
    }
    try {
      const fRes = await api.getCustomFonts()
      if (fRes.isSuccess && Array.isArray(fRes.data)) {
        customFonts.value = fRes.data
        writeLocalJson('legado_custom_fonts_cache', fRes.data)
        void registerCustomFonts(fRes.data)
      }
    } catch {
      // ignore
    }
    resolveFontFamily(config.value.fontId, config.value.customFontName)
  }

  let saveTimer: number | undefined
  function updateConfig(patch: Partial<WebReadConfig>) {
    config.value = { ...config.value, ...patch }
    localStorage.setItem('legado_web_read_config', JSON.stringify(config.value))
    resolveFontFamily(config.value.fontId, config.value.customFontName)
    window.clearTimeout(saveTimer)
    saveTimer = window.setTimeout(() => {
      api.saveReadConfig(config.value).catch(() => {})
    }, 400)
  }

  function updateBookProgressInShelf(
    bookUrl: string,
    durChapterIndex: number,
    durChapterPos: number,
    durChapterTitle?: string,
  ) {
    const now = Date.now()
    const target = shelf.value.find(b => b.bookUrl === bookUrl)
    if (target) {
      target.durChapterIndex = durChapterIndex
      target.durChapterPos = durChapterPos
      if (durChapterTitle) target.durChapterTitle = durChapterTitle
      target.durChapterTime = now
    }
    if (currentBook.value && currentBook.value.bookUrl === bookUrl) {
      currentBook.value.durChapterIndex = durChapterIndex
      currentBook.value.durChapterPos = durChapterPos
      if (durChapterTitle) currentBook.value.durChapterTitle = durChapterTitle
      currentBook.value.durChapterTime = now
    }
  }

  return {
    shelf,
    groups,
    customFonts,
    currentBook,
    catalog,
    config,
    activeFontFamily,
    isDarkTheme,
    loadShelf,
    loadConfigAndFonts,
    updateConfig,
    updateBookProgressInShelf,
  }
})
