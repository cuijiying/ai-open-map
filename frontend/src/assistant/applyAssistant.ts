import { loadSession, clearSession } from '../api'
import { LAYERS } from '../layers'
import { isBasemapId, isThemeId, emptyOverrides, loadThemeOverrides, paintLayers, resetStoredStyles, OpacityKey, StyleOverrides, ThemeId } from '../mapStyle'
import { useExportSession } from '../exportSession'
import { useMapSession } from '../store/mapSession'
import { useProjectCommands } from '../projectCommands'
import { useShareSession } from '../shareSession'
import { MapAction, MarkerPoint, RegionOption } from '../types'

type Visible = Record<string, boolean>
type Filters = Record<string, string[] | undefined>

export interface AssistantHost {
  regions: RegionOption[]
  setVisible: (update: (current: Visible) => Visible) => void
  setFilters: (update: (current: Filters) => Filters) => void
  setMarkers: (markers: MarkerPoint[]) => void
  setThemeId: (id: ThemeId) => void
  setStyleOverrides: (update: StyleOverrides | ((current: StyleOverrides) => StyleOverrides)) => void
  includeRegion: (code: string) => void
  fitMapRegions: () => void
  openDock: (panel: 'layers' | 'data' | 'style') => void
  closeDock: () => void
  closeAssistant: () => void
  openModels: () => void
  ingest: (args: Record<string, string>) => Promise<string>
}

export async function applyAssistantActions(actions: MapAction[], host: AssistantHost): Promise<string[]> {
  const notes: string[] = []
  host.setVisible((current) => {
    const next = { ...current }
    for (const action of actions) {
      if (action.type === 'show_layers') {
        action.layers?.forEach((layer) => { next[layer] = true })
      }
      if (action.type === 'hide_layers') {
        action.layers?.forEach((layer) => { next[layer] = false })
      }
      if (action.type === 'only_layers') {
        LAYERS.forEach((layer) => { next[layer.id] = action.layers?.includes(layer.id) ?? false })
      }
    }
    return next
  })
  host.setFilters((current) => {
    const next = { ...current }
    for (const action of actions) {
      if (action.type === 'only_layers') {
        LAYERS.forEach((layer) => { next[layer.id] = undefined })
      }
      if ((action.type === 'show_layers' || action.type === 'only_layers') && action.filters) {
        Object.entries(action.filters).forEach(([layer, subtypes]) => { next[layer] = subtypes })
      }
      if (action.type === 'show_layers' && action.layers && !action.filters) {
        action.layers.forEach((layer) => { next[layer] = undefined })
      }
    }
    return next
  })

  for (const action of actions) {
    const args = action.args ?? {}
    if (action.type === 'fly_to' && action.center && action.center.length >= 2) {
      if (action.regionCode) {
        host.includeRegion(action.regionCode)
      }
      useMapSession.getState().flyTo([action.center[0], action.center[1]], action.zoom ?? 11)
    }
    if (action.type === 'markers') {
      host.setMarkers(action.points ?? [])
    }
    if (action.type === 'clear_markers') {
      host.setMarkers([])
    }
    if (action.type === 'set_style' && action.label === 'reset') {
      resetStoredStyles()
      host.setThemeId('light')
      host.setStyleOverrides(emptyOverrides())
    } else if (action.type === 'set_style' && isThemeId(action.label)) {
      host.setThemeId(action.label)
      host.setStyleOverrides(loadThemeOverrides(action.label))
    }
    if (action.type === 'paint_layer' && action.label && action.layers && action.layers.length > 0) {
      const layers = action.layers
      const color = action.label
      const actionFilters = action.filters
      host.setStyleOverrides((current) => paintLayers(current, layers, color, actionFilters))
    }
    if (action.type === 'zoom') {
      const delta = Number(args.delta ?? '1')
      const state = useMapSession.getState()
      const step = Number.isFinite(delta) ? delta : 1
      state.flyTo(state.center, Math.min(16, Math.max(2, state.zoom + step)))
    }
    if (action.type === 'fit_regions') {
      if (useMapSession.getState().mapRegions.length === 0) {
        notes.push('还没有勾选省份，无法缩放。')
      } else {
        host.fitMapRegions()
      }
    }
    if (action.type === 'set_map_regions') {
      notes.push(applyRegions(args, host))
    }
    if (action.type === 'open_dock') {
      const panel = args.panel === 'data' || args.panel === 'style' ? args.panel : 'layers'
      host.openDock(panel)
    }
    if (action.type === 'close_dock') {
      host.closeDock()
    }
    if (action.type === 'close_assistant') {
      host.closeAssistant()
    }
    if (action.type === 'open_models') {
      host.openModels()
    }
    if (action.type === 'set_basemap') {
      if (!isBasemapId(args.id)) {
        notes.push('不认识这个底图。')
      } else {
        const id = args.id
        host.setStyleOverrides((current) => ({ ...current, basemap: id }))
      }
    }
    if (action.type === 'set_labels') {
      const on = args.on !== 'false'
      host.setStyleOverrides((current) => ({ ...current, labels: on ? undefined : false }))
    }
    if (action.type === 'set_width') {
      const value = Number(args.value)
      if (!Number.isFinite(value)) {
        notes.push('线宽没有听清。可以说「线宽调到 1.5」。')
      } else {
        const width = Math.min(2, Math.max(0.6, value))
        host.setStyleOverrides((current) => ({ ...current, widthScale: Math.abs(width - 1) < 0.001 ? undefined : width }))
      }
    }
    if (action.type === 'set_opacity') {
      notes.push(applyOpacity(args, host))
    }
    if (action.type === 'export_data') {
      if (!ensureLogin()) {
        notes.push('导出需要登录。正在打开登录页。')
        continue
      }
      const format = args.format === 'shp' || args.format === 'kml' || args.format === 'geojson' ? args.format : undefined
      const scope = args.scope === 'regions' || args.scope === 'admins' || args.scope === 'bbox' ? args.scope : undefined
      if (args.run === 'true' && !format) {
        notes.push('请说明导出格式：GeoJSON、Shapefile 或 KML。')
        continue
      }
      const layers = layerList(action)
      const regionCodes = splitCodes(args.regions)
      useExportSession.getState().requestExport({
        format,
        scope,
        layers: layers.length > 0 ? layers : undefined,
        adminLevel: args.adminLevel === 'county' || args.adminLevel === 'all' ? args.adminLevel : args.adminLevel === 'city' ? 'city' : undefined,
        adminNames: splitNames(args.adminNames),
        regionCodes: regionCodes.length > 0 ? regionCodes : undefined,
        run: args.run === 'true',
        draw: args.draw === 'true'
      })
    }
    if (action.type === 'tile_share') {
      if (!ensureLogin()) {
        notes.push('生成切片需要登录。正在打开登录页。')
        continue
      }
      const layers = layerList(action)
      const days = args.days === '90' ? 90 : args.days === '30' ? 30 : 7
      useShareSession.getState().requestShare({
        layers: layers.length > 0 ? layers : undefined,
        scope: args.scope === 'bbox' ? 'bbox' : 'regions',
        days,
        run: args.run !== 'false',
        copy: args.copy === 'xyz' ? 'xyz' : args.copy === 'tilejson' ? 'tilejson' : undefined,
        regionCodes: splitCodes(args.regions)
      })
    }
    if (action.type === 'project') {
      const op = args.op === 'save' || args.op === 'load' || args.op === 'share' ? args.op : 'open'
      if ((op === 'save' || op === 'share') && !ensureLogin()) {
        notes.push('项目操作需要登录。正在打开登录页。')
        continue
      }
      useProjectCommands.getState().send({ op, name: args.name || action.label })
    }
    if (action.type === 'ingest_job') {
      notes.push(await host.ingest(args))
    }
    if (action.type === 'sign_in') {
      if (loadSession()) {
        notes.push('你已经登录，可以直接操作地图。')
      } else {
        notes.push('请先登录。正在打开登录页。')
        window.location.assign('/login')
      }
    }
    if (action.type === 'sign_out') {
      clearSession()
      notes.push('已退出登录。')
      window.location.assign('/login')
    }
  }
  return notes.filter((item) => item.trim().length > 0)
}

function applyRegions(args: Record<string, string>, host: AssistantHost) {
  const requested = splitCodes(args.codes)
  const known = host.regions.length === 0
    ? requested
    : requested.filter((code) => host.regions.some((item) => item.code === code))
  if (requested.length > 0 && known.length === 0) {
    return '省份列表里还没有这些地区，没有改地图上的勾选。'
  }
  const current = useMapSession.getState().mapRegions
  const next = args.mode === 'add'
    ? [...current, ...known.filter((code) => !current.includes(code))]
    : known
  useMapSession.getState().setMapRegions(next)
  if (next.length === 1) {
    const region = host.regions.find((item) => item.code === next[0])
    if (region) {
      useMapSession.getState().flyTo([region.lon, region.lat], region.zoom)
    }
  }
  if (next.length === 0) {
    return '已取消地图上的省份。'
  }
  const names = next.map((code) => host.regions.find((item) => item.code === code)?.name ?? code)
  return `地图已勾选${names.join('、')}。`
}

function applyOpacity(args: Record<string, string>, host: AssistantHost) {
  const key = args.key
  if (key !== 'landuseOpacity' && key !== 'waterOpacity' && key !== 'buildingOpacity') {
    return '只能调整用地、水面或建筑的透明度。'
  }
  const parsed = Number(args.value)
  if (!Number.isFinite(parsed)) {
    return '透明度没有听清。可以说「水面透明度 0.5」。'
  }
  const value = Math.min(1, Math.max(0.1, parsed))
  host.setStyleOverrides((current) => ({ ...current, opacity: { ...current.opacity, [key as OpacityKey]: value } }))
  return ''
}

function layerList(action: MapAction) {
  const raw = action.layers?.length ? action.layers : (action.args?.layers ?? '').split(',')
  return raw.map((item) => item.trim()).filter((id) => LAYERS.some((layer) => layer.id === id))
}

function splitCodes(value?: string) {
  return (value ?? '').split(',').map((item) => item.trim()).filter(Boolean)
}

function splitNames(value?: string) {
  return (value ?? '').split(/[、,，]/).map((item) => item.trim()).filter(Boolean)
}

function ensureLogin() {
  if (loadSession()) {
    return true
  }
  window.location.assign('/login')
  return false
}
