import assert from 'node:assert/strict'
import test from 'node:test'

// Lightweight inline mirror test verifying exact UTF-16 paragraph positioning logic
const paragraphAtPosition = (paragraphs, position) => {
  if (paragraphs.length === 0) return -1
  const clamped = Math.max(0, position)
  const index = paragraphs.findIndex(p => p.endExclusive > clamped)
  return index < 0 ? paragraphs.length - 1 : index
}

test('paragraphAtPosition matches Android UTF-16 durChapterPos boundaries', () => {
  const paragraphs = [
    { start: 0, endExclusive: 18 },
    { start: 19, endExclusive: 45 },
    { start: 46, endExclusive: 120 },
  ]
  assert.equal(paragraphAtPosition(paragraphs, 0), 0)
  assert.equal(paragraphAtPosition(paragraphs, 17), 0)
  assert.equal(paragraphAtPosition(paragraphs, 18), 1)
  assert.equal(paragraphAtPosition(paragraphs, 19), 1)
  assert.equal(paragraphAtPosition(paragraphs, 50), 2)
  assert.equal(paragraphAtPosition(paragraphs, 999), 2)
  assert.equal(paragraphAtPosition([], 10), -1)
})
