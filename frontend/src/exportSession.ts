import { create } from 'zustand'
import { AdminCatalog } from './types'

export type ExportScopeMode = 'regions' | 'bbox' | 'admins'
export type AdminLevelFilter = 'city' | 'county' | 'all'
export type BBox = [number, number, number, number]

const MAX_ADMINS = 300

export interface ExportIntent {
  id: number
  format?: 'geojson' | 'shp' | 'kml'
  scope?: ExportScopeMode
  layers?: string[]
  adminLevel?: AdminLevelFilter
  adminNames?: string[]
  regionCodes?: string[]
  run: boolean
  draw?: boolean
}

let exportIntentSeq = 1

interface ExportUiState {
  active: boolean
  scope: ExportScopeMode
  adminIds: string[]
  adminLevel: AdminLevelFilter
  catalog: AdminCatalog | null
  box: BBox | null
  draw: boolean
  sample: GeoJSON.FeatureCollection | null
  sampleTotal: number
  sampleReady: boolean
  intent: ExportIntent | null
  setActive: (active: boolean) => void
  setScope: (scope: ExportScopeMode) => void
  setAdminIds: (ids: string[]) => void
  toggleAdmin: (id: string) => void
  setAdminLevel: (level: AdminLevelFilter) => void
  setCatalog: (catalog: AdminCatalog | null) => void
  setBox: (box: BBox | null) => void
  setDraw: (draw: boolean) => void
  setSampleResult: (sample: GeoJSON.FeatureCollection | null, total: number, ready: boolean) => void
  requestExport: (intent: Omit<ExportIntent, 'id'>) => void
}

export const useExportSession = create<ExportUiState>((set) => ({
  active: false,
  scope: 'bbox',
  adminIds: [],
  adminLevel: 'city',
  catalog: null,
  box: null,
  draw: false,
  sample: null,
  sampleTotal: 0,
  sampleReady: false,
  intent: null,
  setActive: (active) => set(active
    ? { active }
    : { active: false, draw: false, sample: null, sampleTotal: 0, sampleReady: false }),
  setScope: (scope) => set((state) => ({ scope, draw: scope === 'bbox' ? state.draw : false })),
  setAdminIds: (ids) => set({ adminIds: ids.slice(0, MAX_ADMINS) }),
  toggleAdmin: (id) => set((state) => {
    if (state.adminIds.includes(id)) {
      return { adminIds: state.adminIds.filter((item) => item !== id) }
    }
    if (state.adminIds.length >= MAX_ADMINS) {
      return state
    }
    return { adminIds: [...state.adminIds, id] }
  }),
  setAdminLevel: (adminLevel) => set({ adminLevel }),
  setCatalog: (catalog) => set({ catalog }),
  setBox: (box) => set({ box }),
  setDraw: (draw) => set({ draw }),
  setSampleResult: (sample, sampleTotal, sampleReady) => set({ sample, sampleTotal, sampleReady }),
  requestExport: (intent) => set({ intent: { ...intent, id: exportIntentSeq++ } })
}))
