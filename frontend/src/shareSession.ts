import { create } from 'zustand'

export interface ShareIntent {
  id: number
  layers?: string[]
  scope?: 'regions' | 'bbox'
  days?: 7 | 30 | 90
  run: boolean
  copy?: 'tilejson' | 'xyz'
  regionCodes?: string[]
}

let shareIntentSeq = 1

interface ShareUiState {
  intent: ShareIntent | null
  requestShare: (intent: Omit<ShareIntent, 'id'>) => void
}

export const useShareSession = create<ShareUiState>((set) => ({
  intent: null,
  requestShare: (intent) => set({ intent: { ...intent, id: shareIntentSeq++ } })
}))
