export interface LiteraryCoverStyle {
  bg: string
  accent: string
  text: string
  border: string
}

const COVER_PALETTES: LiteraryCoverStyle[] = [
  { bg: '#2B413B', accent: '#A8C7BC', text: '#F2F5F3', border: '#3E5B52' }, // 墨竹
  { bg: '#2B3A4E', accent: '#A6BFD9', text: '#F1F4F8', border: '#3E526D' }, // 黛青
  { bg: '#4E3A2F', accent: '#DBC3AE', text: '#F7F3EE', border: '#6A5041' }, // 沉檀
  { bg: '#473645', accent: '#D4BDD1', text: '#F6F2F5', border: '#614B5F' }, // 藕荷
  { bg: '#3B4236', accent: '#C2CCB7', text: '#F4F6F1', border: '#535C4C' }, // 松烟
  { bg: '#513737', accent: '#DFBABA', text: '#F8F2F2', border: '#6E4C4C' }, // 绛纱
  { bg: '#323A40', accent: '#B6C2CA', text: '#F2F4F6', border: '#48535B' }, // 苍岩
]

export function getLiteraryCoverStyle(seed: string): LiteraryCoverStyle {
  let hash = 0
  for (let i = 0; i < seed.length; i++) {
    hash = (hash * 31 + seed.charCodeAt(i)) | 0
  }
  return COVER_PALETTES[Math.abs(hash) % COVER_PALETTES.length]
}
