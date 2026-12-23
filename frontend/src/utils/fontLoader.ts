import type { FontInfo } from '@/types'
import { getCachedAssetUrl } from '@/utils/assetCache'

export interface ReaderFontOption {
  id: string
  label: string
  preview: string
  family: string
  badge?: string
}

export const BUILTIN_FONTS: ReaderFontOption[] = [
  {
    id: 'lxgw-wenkai',
    label: '霞鹜文楷',
    preview: '清风不识字，何故乱翻书',
    family: "'LXGW WenKai Screen', 'Kaiti SC', 'STKaiti', serif",
    badge: '内置分片',
  },
  {
    id: 'serif',
    label: '雅致宋体',
    preview: '清风不识字，何故乱翻书',
    family: "'Source Han Serif SC', 'Noto Serif SC', 'Songti SC', 'STSong', SimSun, serif",
  },
  {
    id: 'sans',
    label: '现代黑体',
    preview: '清风不识字，何故乱翻书',
    family: "'PingFang SC', 'Hiragino Sans GB', 'Noto Sans SC', 'Microsoft YaHei', sans-serif",
  },
  {
    id: 'fangsong',
    label: '典雅仿宋',
    preview: '清风不识字，何故乱翻书',
    family: "'FangSong', 'STFangsong', 'Noto Serif SC', serif",
  },
]

let lxgwLoaded = false
const registeredCustomFonts = new Set<string>()

/**
 * Dynamically imports self-hosted unicode-range sliced LXGW WenKai Screen CSS
 * only when selected — zero CDN calls, minimal transfer per chapter.
 */
export async function ensureLxgwWenKaiLoaded() {
  if (lxgwLoaded) return
  lxgwLoaded = true
  await import('lxgw-wenkai-screen-webfont/lxgwwenkaiscreen.css')
}

export async function registerCustomFonts(fonts: FontInfo[]) {
  if (!fonts.length) return
  const pending = fonts.filter(f => !registeredCustomFonts.has(f.name))
  if (pending.length === 0) return

  const rules: string[] = []
  await Promise.all(
    pending.map(async f => {
      registeredCustomFonts.add(f.name)
      const localUrl = (await getCachedAssetUrl('font', f.url)) || f.url
      rules.push(
        `@font-face { font-family: '${f.name.replace(/'/g, "\\'")}'; src: url('${localUrl}') format('${f.format}'); font-display: swap; }`,
      )
    }),
  )
  if (rules.length > 0) {
    const style = document.createElement('style')
    style.dataset.legadoCustomFonts = 'true'
    style.textContent = rules.join('\n')
    document.head.appendChild(style)
  }
}

export function resolveFontFamily(fontId: string, customFontName: string): string {
  if (fontId === 'lxgw-wenkai') {
    void ensureLxgwWenKaiLoaded()
    return BUILTIN_FONTS[0].family
  }
  if (fontId.startsWith('server:')) {
    const name = fontId.slice('server:'.length)
    return `'${name}', 'PingFang SC', serif`
  }
  if (fontId === 'custom' && customFontName.trim()) {
    return `'${customFontName.trim()}', 'PingFang SC', serif`
  }
  return BUILTIN_FONTS.find(f => f.id === fontId)?.family ?? BUILTIN_FONTS[0].family
}
