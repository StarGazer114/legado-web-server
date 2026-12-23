import { defineStore } from 'pinia'
import { ref } from 'vue'

export interface ToastMessage {
  id: number
  text: string
  type: 'info' | 'error'
}

export const useToastStore = defineStore('toast', () => {
  const items = ref<ToastMessage[]>([])
  let nextId = 1

  function show(text: string, type: 'info' | 'error' = 'info', duration = 2600) {
    const id = nextId++
    items.value.push({ id, text, type })
    window.setTimeout(() => {
      items.value = items.value.filter(i => i.id !== id)
    }, duration)
  }

  function error(text: string) {
    show(text, 'error', 3600)
  }

  return { items, show, error }
})
