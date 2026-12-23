import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { api } from '@/api/client'
import type { SyncStatusResponse } from '@/types'
import { MD3_SEED_PRESETS, applyMd3Palette, extractDominantHex } from '@/utils/monetColor'

export const useAppStore = defineStore('app', () => {
  const darkMode = ref(localStorage.getItem('legado_shell_dark') === 'true')
  const seedHex = ref(localStorage.getItem('legado_md3_seed') || MD3_SEED_PRESETS[0].hex)
  const monetCoverEnabled = ref(localStorage.getItem('legado_monet_cover') !== 'false')
  const dynamicHex = ref<string | null>(null)
  const shelfView = ref<'grid' | 'list'>(
    (localStorage.getItem('legado_shelf_view') as 'grid' | 'list') || 'grid',
  )
  const shelfSort = ref<number>(Number(localStorage.getItem('legado_shelf_sort') || '0'))
  const syncStatus = ref<SyncStatusResponse | null>(null)
  const syncing = ref(false)

  function refreshPalette() {
    const activeHex = monetCoverEnabled.value && dynamicHex.value ? dynamicHex.value : seedHex.value
    applyMd3Palette(activeHex, darkMode.value)
    document.documentElement.dataset.theme = darkMode.value ? 'dark' : 'light'
    const meta = document.querySelector('meta[name="theme-color"]')
    if (meta) meta.setAttribute('content', darkMode.value ? '#121413' : '#F6F7F5')
  }

  watch([darkMode, seedHex, monetCoverEnabled, dynamicHex], () => {
    localStorage.setItem('legado_shell_dark', String(darkMode.value))
    localStorage.setItem('legado_md3_seed', seedHex.value)
    localStorage.setItem('legado_monet_cover', String(monetCoverEnabled.value))
    refreshPalette()
  }, { immediate: true })

  watch(shelfView, v => localStorage.setItem('legado_shelf_view', v))
  watch(shelfSort, v => localStorage.setItem('legado_shelf_sort', String(v)))

  async function applyCoverMonet(coverUrl?: string) {
    if (!monetCoverEnabled.value || !coverUrl) {
      dynamicHex.value = null
      return
    }
    const extracted = await extractDominantHex(api.getProxyCoverUrl(coverUrl))
    if (extracted) dynamicHex.value = extracted
  }

  async function loadSyncStatus() {
    try {
      const res = await api.getSyncStatus()
      if (res.isSuccess) syncStatus.value = res.data
    } catch {
      // ignore if unauthenticated
    }
  }

  return {
    darkMode,
    seedHex,
    monetCoverEnabled,
    dynamicHex,
    shelfView,
    shelfSort,
    syncStatus,
    syncing,
    refreshPalette,
    applyCoverMonet,
    loadSyncStatus,
  }
})
