export interface RegionOption {
  code: string
  name: string
  lon: number
  lat: number
  zoom: number
  featureCount: number
}

export interface LayerCount {
  layer: string
  label: string
  count: number
}

export interface ExportPreview {
  regions: string[]
  scope: 'regions' | 'bbox' | 'admins' | string
  bbox?: number[] | null
  crs: string
  limit: number
  total: number
  exceedsLimit: boolean
  layers: { layer: string; label: string; count: number; empty: boolean }[]
  formats: string[]
  admins?: { id: string; name: string; level: string; levelLabel: string; region: string }[]
  scopeLabel?: string
}

export interface ExportSample {
  limit: number
  returned: number
  truncated: boolean
  total: number
  geojson: GeoJSON.FeatureCollection
}

export interface AdminLevelInfo {
  code: string
  label: string
  adminLevels: string[]
  count: number
  available: boolean
  note: string
}

export interface AdminUnit {
  id: string
  region: string
  regionName: string
  osmId: number
  osmType: string
  level: string
  levelLabel: string
  adminLevel: string
  name: string
  parentId?: string | null
  bbox?: number[] | null
  geometry?: GeoJSON.Geometry | null
}

export interface AdminCatalog {
  regions: string[]
  levels: AdminLevelInfo[]
  units: AdminUnit[]
}

export interface JobView {
  id: number
  regionCode: string
  regionName: string
  status: string
  phase: string
  progress: number
  message?: string
  sourceUrl?: string
  fileBytes?: number
  featureCount?: number
  layerCounts?: Record<string, number>
  triggerType: string
  startedAt?: string
  finishedAt?: string
  error?: string
}

export interface SourceOption {
  id: string
  name: string
  url: string
  note?: string
}

export interface SourceProbe {
  id: string
  name: string
  url: string
  ok: boolean
  elapsedMs: number
  message: string
}

export function sourceLabel(url?: string) {
  if (!url) {
    return ''
  }
  if (url.includes('openstreetmap.fr')) {
    return 'OSM France'
  }
  if (url.includes('geofabrik.de')) {
    return 'Geofabrik'
  }
  return '其他源'
}

export interface PrebuildStatus {
  state: 'IDLE' | 'RUNNING' | 'SUCCESS' | 'FAILED' | string
  progress: number
  message?: string
  maxZoom?: number
  regions?: string[]
  layers?: string[]
  tileCount?: number
}

export interface LogView {
  id: number
  phase: string
  level: string
  message: string
  createdAt: string
}

export interface ModelView {
  id: number
  name: string
  baseUrl: string
  apiKeyMasked: string
  hasKey: boolean
  model: string
  protocol: 'chat' | 'responses' | string
  temperature: number
  enabled: boolean
}

export interface MarkerPoint {
  name?: string
  layer?: string
  subtype?: string
  lon: number
  lat: number
}

export interface MapAction {
  type: string
  layers?: string[]
  filters?: Record<string, string[]>
  center?: [number, number]
  zoom?: number
  label?: string
  points?: MarkerPoint[]
  regionCode?: string
  args?: Record<string, string>
}

export interface SpeechStatus {
  serverStt: boolean
  serverTts: boolean
  message: string
}

export interface DataTable {
  title: string
  columns: string[]
  rows: (string | number)[][]
}

export interface ChatResponse {
  reply: string
  source: string
  actions: MapAction[]
  tables: DataTable[]
  choices?: string[]
}

export interface ChatMessage {
  role: 'user' | 'assistant' | 'error'
  content: string
  tables?: DataTable[]
  source?: string
  choices?: string[]
  notes?: string[]
}
