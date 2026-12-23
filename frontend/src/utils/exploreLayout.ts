import type { ExploreKindItem } from '@/types'

export interface ExploreRowCell {
  kind: ExploreKindItem
  span: number
}

/**
 * Exact 1:1 port of legado-with-MD3 ExploreKindLayout.kt `calculateFlexRows`
 * Distributes ExploreKind items across a `maxSpan` (default 6) column grid respecting
 * `layout_wrapBefore`, `layout_flexBasisPercent`, and `layout_flexGrow`.
 */
export function calculateExploreKindRows(
  kinds: ExploreKindItem[],
  maxSpan = 6,
): ExploreRowCell[][] {
  const rows: ExploreRowCell[][] = []
  let currentRow: ExploreRowCell[] = []
  let currentSpan = 0

  function fillCurrentRowTail() {
    if (currentRow.length === 0) return
    const remain = maxSpan - currentSpan
    if (remain <= 0) return
    const distinctSpans = new Set(currentRow.map(c => c.span))
    if (distinctSpans.size === 1 && currentRow.length > 1) {
      const addEach = Math.floor(remain / currentRow.length)
      let extra = remain % currentRow.length
      currentRow = currentRow.map(cell => {
        const add = addEach + (extra > 0 ? 1 : 0)
        if (extra > 0) extra -= 1
        return { kind: cell.kind, span: cell.span + add }
      })
    } else {
      const last = currentRow[currentRow.length - 1]
      currentRow[currentRow.length - 1] = { kind: last.kind, span: last.span + remain }
    }
    currentSpan += remain
  }

  for (const kind of kinds) {
    const st = kind.style || {
      layout_flexGrow: 0,
      layout_flexShrink: 1,
      layout_alignSelf: 'auto',
      layout_flexBasisPercent: -1,
      layout_wrapBefore: false,
    }
    const isHeader = isSectionHeaderKind(kind)
    let span: number
    if (st.layout_wrapBefore || st.layout_flexBasisPercent >= 1.0 || (isHeader && st.layout_flexBasisPercent <= 0)) {
      span = maxSpan
    } else if (st.layout_flexBasisPercent > 0) {
      span = Math.max(1, Math.min(maxSpan, Math.round(maxSpan * st.layout_flexBasisPercent)))
    } else if (st.layout_flexGrow > 0) {
      span = 3
    } else {
      span = 2
    }

    if ((st.layout_wrapBefore && currentRow.length > 0) || currentSpan + span > maxSpan) {
      fillCurrentRowTail()
      rows.push(currentRow)
      currentRow = []
      currentSpan = 0
    }
    currentRow.push({ kind, span })
    currentSpan += span
    if (currentSpan >= maxSpan) {
      rows.push(currentRow)
      currentRow = []
      currentSpan = 0
    }
  }

  if (currentRow.length > 0) {
    fillCurrentRowTail()
    rows.push(currentRow)
  }

  return rows
}

export function isSectionHeaderKind(kind: ExploreKindItem): boolean {
  const type = (kind.type || 'url').toLowerCase()
  return type === 'url' && !kind.url && !kind.action
}

export function isLoadableExploreKind(kind: ExploreKindItem): boolean {
  const type = (kind.type || 'url').toLowerCase()
  return type === 'url' && Boolean(kind.url && kind.url.trim())
}

export function loadableExploreKinds(kinds: ExploreKindItem[]): ExploreKindItem[] {
  const seen = new Set<string>()
  const out: ExploreKindItem[] = []
  for (const k of kinds) {
    if (!isLoadableExploreKind(k)) continue
    const key = `${k.title}\u0000${k.url}`
    if (seen.has(key)) continue
    seen.add(key)
    out.push(k)
  }
  return out
}

export function exploreKindKey(kind: ExploreKindItem): string {
  return `${kind.title.length}:${kind.title}:${kind.url || ''}`
}
