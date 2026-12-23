/**
 * Pure helper computing contiguous [from, limit] bundle fetch chunks
 * prioritized from the user's current reading position forward, then backfilling
 * earlier chapters, skipping chunks that are already completely cached locally.
 */
export interface BundleChunkSpec {
  from: number
  limit: number
}

export function buildMissingChunkPlan(
  totalChapters: number,
  startIndex: number,
  cachedIndices: ReadonlySet<number>,
  chunkSize = 60,
): BundleChunkSpec[] {
  const total = Math.max(0, Math.floor(totalChapters))
  if (total === 0) return []
  const size = Math.max(1, Math.floor(chunkSize))
  const safeStart = Math.min(Math.max(0, Math.floor(startIndex)), total - 1)

  const ranges: BundleChunkSpec[] = []

  const scanRange = (rangeStart: number, rangeEndExclusive: number) => {
    let cursor = rangeStart
    while (cursor < rangeEndExclusive) {
      // Advance to first uncached chapter index
      while (cursor < rangeEndExclusive && cachedIndices.has(cursor)) {
        cursor++
      }
      if (cursor >= rangeEndExclusive) break

      const chunkFrom = cursor
      const chunkMaxEnd = Math.min(rangeEndExclusive, chunkFrom + size)
      // Trim trailing already-cached indices inside this chunk window
      let lastUncached = chunkFrom
      for (let i = chunkFrom; i < chunkMaxEnd; i++) {
        if (!cachedIndices.has(i)) lastUncached = i
      }
      const limit = lastUncached - chunkFrom + 1
      ranges.push({ from: chunkFrom, limit })
      cursor = chunkMaxEnd
    }
  }

  // 1. Prioritize from current reading chapter forward
  scanRange(safeStart, total)
  // 2. Backfill chapters before current reading position
  if (safeStart > 0) {
    scanRange(0, safeStart)
  }

  return ranges
}
