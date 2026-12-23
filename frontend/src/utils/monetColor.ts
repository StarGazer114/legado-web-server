import { getCachedAssetUrl } from '@/utils/assetCache'

export interface SeedPreset {
  id: string
  name: string
  hex: string
}

export const MD3_SEED_PRESETS: SeedPreset[] = [
  { id: 'bamboo', name: '墨竹青', hex: '#2F5D50' },
  { id: 'indigo', name: '靛青蓝', hex: '#33537D' },
  { id: 'amber', name: '琥珀褐', hex: '#7C5836' },
  { id: 'plum', name: '梅子灰', hex: '#68516B' },
]

function hexToRgb(hex: string): [number, number, number] {
  const clean = hex.replace('#', '').trim()
  const full = clean.length === 3 ? clean.split('').map(c => c + c).join('') : clean.padEnd(6, '0')
  const num = parseInt(full.slice(0, 6), 16)
  return [(num >> 16) & 255, (num >> 8) & 255, num & 255]
}

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  const rn = r / 255
  const gn = g / 255
  const bn = b / 255
  const max = Math.max(rn, gn, bn)
  const min = Math.min(rn, gn, bn)
  let h = 0
  let s = 0
  const l = (max + min) / 2
  if (max !== min) {
    const d = max - min
    s = l > 0.5 ? d / (2 - max - min) : d / (max + min)
    switch (max) {
      case rn:
        h = (gn - bn) / d + (gn < bn ? 6 : 0)
        break
      case gn:
        h = (bn - rn) / d + 2
        break
      default:
        h = (rn - gn) / d + 4
        break
    }
    h *= 60
  }
  return [Math.round(h), Math.round(s * 100), Math.round(l * 100)]
}

function hsl(h: number, s: number, l: number): string {
  return `hsl(${Math.round(h)}, ${Math.round(s)}%, ${Math.round(l)}%)`
}

/**
 * Generates a calm Material Design 3 tonal palette from any seed color
 * while keeping chroma restrained for comfortable long-session reading.
 */
export function applyMd3Palette(seedHex: string, dark: boolean) {
  const [r, g, b] = hexToRgb(seedHex)
  const [h, rawS] = rgbToHsl(r, g, b)
  const s = Math.min(46, Math.max(22, rawS))
  const neutralS = Math.min(12, Math.max(5, Math.round(s * 0.25)))
  const root = document.documentElement

  if (!dark) {
    root.style.setProperty('--md-primary', hsl(h, s, 32))
    root.style.setProperty('--md-on-primary', '#FFFFFF')
    root.style.setProperty('--md-primary-container', hsl(h, Math.min(42, s + 6), 88))
    root.style.setProperty('--md-on-primary-container', hsl(h, s, 16))
    root.style.setProperty('--md-secondary-container', hsl(h, Math.round(s * 0.5), 90))
    root.style.setProperty('--md-on-secondary-container', hsl(h, Math.round(s * 0.5), 18))
    root.style.setProperty('--md-surface', hsl(h, neutralS, 97))
    root.style.setProperty('--md-surface-container-low', hsl(h, neutralS, 94.5))
    root.style.setProperty('--md-surface-container', hsl(h, neutralS, 91.5))
    root.style.setProperty('--md-surface-container-high', hsl(h, neutralS, 88))
    root.style.setProperty('--md-surface-elevated', '#FFFFFF')
    root.style.setProperty('--md-on-surface', hsl(h, 10, 12))
    root.style.setProperty('--md-on-surface-variant', hsl(h, 8, 36))
    root.style.setProperty('--md-outline', hsl(h, 8, 72))
    root.style.setProperty('--md-outline-variant', hsl(h, 8, 86))
  } else {
    root.style.setProperty('--md-primary', hsl(h, Math.min(52, s + 8), 72))
    root.style.setProperty('--md-on-primary', hsl(h, s, 14))
    root.style.setProperty('--md-primary-container', hsl(h, s, 24))
    root.style.setProperty('--md-on-primary-container', hsl(h, Math.min(50, s + 10), 90))
    root.style.setProperty('--md-secondary-container', hsl(h, Math.round(s * 0.45), 22))
    root.style.setProperty('--md-on-secondary-container', hsl(h, Math.round(s * 0.45), 88))
    root.style.setProperty('--md-surface', hsl(h, neutralS, 8))
    root.style.setProperty('--md-surface-container-low', hsl(h, neutralS, 11))
    root.style.setProperty('--md-surface-container', hsl(h, neutralS, 14))
    root.style.setProperty('--md-surface-container-high', hsl(h, neutralS, 18))
    root.style.setProperty('--md-surface-elevated', hsl(h, neutralS, 15))
    root.style.setProperty('--md-on-surface', hsl(h, 8, 90))
    root.style.setProperty('--md-on-surface-variant', hsl(h, 6, 66))
    root.style.setProperty('--md-outline', hsl(h, 6, 36))
    root.style.setProperty('--md-outline-variant', hsl(h, 6, 22))
  }
}

const MONET_STORAGE_KEY = 'legado_monet_color_cache'
const monetMemoryCache = new Map<string, string>()

function loadMonetCache(): Record<string, string> {
  try {
    const raw = localStorage.getItem(MONET_STORAGE_KEY)
    return raw ? (JSON.parse(raw) as Record<string, string>) : {}
  } catch {
    return {}
  }
}

function saveMonetColor(key: string, hex: string) {
  monetMemoryCache.set(key, hex)
  try {
    const map = loadMonetCache()
    map[key] = hex
    // Keep cache compact (latest 120 covers)
    const keys = Object.keys(map)
    if (keys.length > 120) {
      for (const k of keys.slice(0, keys.length - 120)) {
        delete map[k]
      }
    }
    localStorage.setItem(MONET_STORAGE_KEY, JSON.stringify(map))
  } catch {
    // ignore quota errors
  }
}

/**
 * Extracts a calm representative accent hex from a book cover URL via Canvas.
 * Uses localStorage + IndexedDB cover blob cache to avoid duplicate HTTP fetches.
 */
export async function extractDominantHex(imageUrl: string): Promise<string | null> {
  if (!imageUrl) return null
  const mem = monetMemoryCache.get(imageUrl)
  if (mem) return mem

  const stored = loadMonetCache()[imageUrl]
  if (stored) {
    monetMemoryCache.set(imageUrl, stored)
    return stored
  }

  const blobUrl = (await getCachedAssetUrl('cover', imageUrl)) || imageUrl
  return new Promise(resolve => {
    const img = new Image()
    img.crossOrigin = 'anonymous'
    img.onload = () => {
      try {
        const canvas = document.createElement('canvas')
        canvas.width = 24
        canvas.height = 36
        const ctx = canvas.getContext('2d')
        if (!ctx) return resolve(null)
        ctx.drawImage(img, 0, 0, 24, 36)
        const data = ctx.getImageData(0, 0, 24, 36).data
        let rSum = 0
        let gSum = 0
        let bSum = 0
        let weightSum = 0
        for (let i = 0; i < data.length; i += 4) {
          const r = data[i]
          const g = data[i + 1]
          const b = data[i + 2]
          const max = Math.max(r, g, b)
          const min = Math.min(r, g, b)
          const sat = max === 0 ? 0 : (max - min) / max
          const lum = (r + g + b) / 3
          if (lum < 25 || lum > 235) continue
          const w = 0.25 + sat * 2
          rSum += r * w
          gSum += g * w
          bSum += b * w
          weightSum += w
        }
        if (weightSum < 1) return resolve(null)
        const toHex = (n: number) => Math.round(n / weightSum).toString(16).padStart(2, '0')
        const hex = `#${toHex(rSum)}${toHex(gSum)}${toHex(bSum)}`
        saveMonetColor(imageUrl, hex)
        resolve(hex)
      } catch {
        resolve(null)
      }
    }
    img.onerror = () => resolve(null)
    img.src = blobUrl
  })
}

export function contrastRatio(hex1: string, hex2: string): number {
  const lum = (hex: string) => {
    const [r, g, b] = hexToRgb(hex).map(v => {
      const c = v / 255
      return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4)
    })
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
  }
  const l1 = lum(hex1)
  const l2 = lum(hex2)
  const lighter = Math.max(l1, l2)
  const darker = Math.min(l1, l2)
  return Number(((lighter + 0.05) / (darker + 0.05)).toFixed(2))
}
