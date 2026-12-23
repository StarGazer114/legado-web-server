import assert from 'node:assert/strict'
import test from 'node:test'

// Mirror test of src/utils/bookCachePlan.ts buildMissingChunkPlan
function buildMissingChunkPlan(totalChapters, startIndex, cachedIndices, chunkSize = 60) {
  const total = Math.max(0, Math.floor(totalChapters))
  if (total === 0) return []
  const size = Math.max(1, Math.floor(chunkSize))
  const safeStart = Math.min(Math.max(0, Math.floor(startIndex)), total - 1)
  const ranges = []

  const scanRange = (rangeStart, rangeEndExclusive) => {
    let cursor = rangeStart
    while (cursor < rangeEndExclusive) {
      while (cursor < rangeEndExclusive && cachedIndices.has(cursor)) cursor++
      if (cursor >= rangeEndExclusive) break
      const chunkFrom = cursor
      const chunkMaxEnd = Math.min(rangeEndExclusive, chunkFrom + size)
      let lastUncached = chunkFrom
      for (let i = chunkFrom; i < chunkMaxEnd; i++) {
        if (!cachedIndices.has(i)) lastUncached = i
      }
      ranges.push({ from: chunkFrom, limit: lastUncached - chunkFrom + 1 })
      cursor = chunkMaxEnd
    }
  }

  scanRange(safeStart, total)
  if (safeStart > 0) scanRange(0, safeStart)
  return ranges
}

test('buildMissingChunkPlan prioritizes reading position forward then backfills earlier chapters', () => {
  // 227-chapter book, user at chapter 100, chapters 100 and 101 already cached
  const cached = new Set([100, 101])
  const plan = buildMissingChunkPlan(227, 100, cached, 60)
  assert.deepEqual(plan, [
    { from: 102, limit: 60 },
    { from: 162, limit: 60 },
    { from: 222, limit: 5 },
    { from: 0, limit: 60 },
    { from: 60, limit: 40 },
  ])
})

test('buildMissingChunkPlan skips completely cached books', () => {
  const all = new Set(Array.from({ length: 10 }, (_, i) => i))
  assert.deepEqual(buildMissingChunkPlan(10, 3, all, 5), [])
})

test('buildMissingChunkPlan trims trailing cached chapters inside a chunk window', () => {
  const cached = new Set([0, 3, 4])
  const plan = buildMissingChunkPlan(5, 0, cached, 5)
  assert.deepEqual(plan, [{ from: 1, limit: 2 }])
})
