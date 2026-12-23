/**
 * Offsets are supplied by the server in Android Legado's UTF-16 chapter body coordinate space.
 * This ensures 100% alignment with Android durChapterPos across both scroll and dual-column modes.
 */
export function paragraphAtPosition(
  paragraphs: ReadonlyArray<{ start: number; endExclusive: number }>,
  position: number,
): number {
  if (paragraphs.length === 0) return -1
  const clamped = Math.max(0, position)
  const index = paragraphs.findIndex(p => p.endExclusive > clamped)
  return index < 0 ? paragraphs.length - 1 : index
}

export function clampChapterPosition(
  paragraphs: ReadonlyArray<{ start: number; endExclusive: number }>,
  paragraphIndex: number,
): number {
  if (paragraphs.length === 0) return 0
  const safe = Math.min(Math.max(0, paragraphIndex), paragraphs.length - 1)
  return paragraphs[safe].start
}

export function computeChapterPercent(
  characterCount: number,
  durChapterPos: number,
): number {
  if (characterCount <= 0) return 0
  return Math.min(100, Math.max(0, Math.round((durChapterPos / characterCount) * 100)))
}
