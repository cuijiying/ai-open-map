import { create } from 'zustand'

interface Note {
  id: number
  text: string
}

interface AssistantFeed {
  items: Note[]
  push: (text: string) => void
  drain: () => string[]
}

let noteSeq = 1

export const useAssistantFeed = create<AssistantFeed>((set, get) => ({
  items: [],
  push: (text) => {
    const clean = text.trim()
    if (!clean) {
      return
    }
    set((state) => ({ items: [...state.items, { id: noteSeq++, text: clean }] }))
  },
  drain: () => {
    const texts = get().items.map((item) => item.text)
    set({ items: [] })
    return texts
  }
}))
