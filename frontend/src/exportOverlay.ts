import { AdminLevelFilter, BBox, ExportScopeMode } from './exportSession'
import { AdminUnit } from './types'

export type Corner = 'sw' | 'se' | 'ne' | 'nw'

export function emptyFeatures(): GeoJSON.FeatureCollection {
  return { type: 'FeatureCollection', features: [] }
}

export function frameBox(west: number, south: number, east: number, north: number): BBox | null {
  const minLon = clamp(Math.min(west, east), -180, 180)
  const maxLon = clamp(Math.max(west, east), -180, 180)
  const minLat = clamp(Math.min(south, north), -90, 90)
  const maxLat = clamp(Math.max(south, north), -90, 90)
  if (!(maxLon > minLon) || !(maxLat > minLat)) {
    return null
  }
  return [minLon, minLat, maxLon, maxLat]
}

/** 过小的矩形当成误点，不写入导出范围。 */
export function normalizeBox(west: number, south: number, east: number, north: number): BBox | null {
  const box = frameBox(west, south, east, north)
  if (!box || box[2] - box[0] < 0.0005 || box[3] - box[1] < 0.0005) {
    return null
  }
  return box
}

export function shiftBox(box: BBox, dLon: number, dLat: number): BBox | null {
  return frameBox(box[0] + dLon, box[1] + dLat, box[2] + dLon, box[3] + dLat)
}

export function resizeBox(box: BBox, corner: Corner, lon: number, lat: number): BBox | null {
  let west = box[0]
  let south = box[1]
  let east = box[2]
  let north = box[3]
  if (corner === 'sw' || corner === 'nw') {
    west = lon
  }
  if (corner === 'se' || corner === 'ne') {
    east = lon
  }
  if (corner === 'sw' || corner === 'se') {
    south = lat
  }
  if (corner === 'nw' || corner === 'ne') {
    north = lat
  }
  return frameBox(west, south, east, north)
}

export function hitBox(
  point: { x: number; y: number },
  box: BBox,
  project: (lngLat: [number, number]) => { x: number; y: number }
): 'inside' | Corner | null {
  const sw = project([box[0], box[1]])
  const se = project([box[2], box[1]])
  const ne = project([box[2], box[3]])
  const nw = project([box[0], box[3]])
  const corners: { id: Corner; x: number; y: number }[] = [
    { id: 'sw', x: sw.x, y: sw.y },
    { id: 'se', x: se.x, y: se.y },
    { id: 'ne', x: ne.x, y: ne.y },
    { id: 'nw', x: nw.x, y: nw.y }
  ]
  for (const corner of corners) {
    if (Math.hypot(corner.x - point.x, corner.y - point.y) <= 12) {
      return corner.id
    }
  }
  const xs = corners.map((corner) => corner.x)
  const ys = corners.map((corner) => corner.y)
  const minX = Math.min(...xs)
  const maxX = Math.max(...xs)
  const minY = Math.min(...ys)
  const maxY = Math.max(...ys)
  if (point.x >= minX && point.x <= maxX && point.y >= minY && point.y <= maxY) {
    return 'inside'
  }
  return null
}

export function boxCollection(box: BBox | null): GeoJSON.FeatureCollection {
  if (!box) {
    return emptyFeatures()
  }
  return {
    type: 'FeatureCollection',
    features: [{
      type: 'Feature',
      properties: { kind: 'bbox' },
      geometry: {
        type: 'Polygon',
        coordinates: [[
          [box[0], box[1]],
          [box[2], box[1]],
          [box[2], box[3]],
          [box[0], box[3]],
          [box[0], box[1]]
        ]]
      }
    }]
  }
}

export function adminCollection(input: {
  active: boolean
  scope: ExportScopeMode
  adminLevel: AdminLevelFilter
  adminIds: string[]
  units: AdminUnit[] | undefined
}): GeoJSON.FeatureCollection {
  if (!input.active || !input.units) {
    return emptyFeatures()
  }
  const selected = new Set(input.adminIds)
  const features: GeoJSON.Feature[] = []
  for (const unit of input.units) {
    const geometry = unit.geometry
    if (!isArea(geometry)) {
      continue
    }
    if (input.scope === 'regions') {
      if (unit.level !== 'province') {
        continue
      }
      features.push(adminFeature(unit, geometry, true))
      continue
    }
    if (input.scope !== 'admins' || unit.level === 'province') {
      continue
    }
    const on = selected.has(unit.id)
    const visible = on || input.adminLevel === 'all' || input.adminLevel === unit.level
    if (!visible) {
      continue
    }
    features.push(adminFeature(unit, geometry, on))
  }
  return { type: 'FeatureCollection', features }
}

export function exportLegend(state: {
  active: boolean
  scope: ExportScopeMode
  adminIds: string[]
  box: BBox | null
  draw: boolean
  sample: GeoJSON.FeatureCollection | null
  sampleTotal: number
  sampleReady: boolean
}): string {
  if (!state.active) {
    return ''
  }
  let scopeText = '当前视野'
  if (state.scope === 'regions') {
    scopeText = '已选省份'
  } else if (state.scope === 'admins') {
    scopeText = state.adminIds.length > 0 ? `已选 ${state.adminIds.length} 个市县` : '尚未选择市县'
  } else if (state.draw) {
    scopeText = '正在框选'
  } else if (state.box) {
    scopeText = '自定义矩形'
  }
  let preview = '调整范围后，彩色要素会画在这里。'
  if (state.scope === 'admins' && state.adminIds.length === 0) {
    preview = '在列表或地图上点选市、县。'
  } else if (state.sampleReady && state.sampleTotal <= 0) {
    preview = '这个范围里没有可导出的要素。'
  } else if (state.sampleReady && state.sample && state.sampleTotal > 0) {
    const shown = state.sample.features.length
    preview = shown < state.sampleTotal
      ? `彩色要素是预览，画出前 ${shown.toLocaleString('zh-CN')} 条，共约 ${state.sampleTotal.toLocaleString('zh-CN')} 条。`
      : `彩色要素就是将要导出的内容，共 ${state.sampleTotal.toLocaleString('zh-CN')} 条。`
  }
  return `导出范围：${scopeText}。${preview}`
}

function adminFeature(unit: AdminUnit, geometry: GeoJSON.Polygon | GeoJSON.MultiPolygon, selected: boolean): GeoJSON.Feature {
  return {
    type: 'Feature',
    properties: {
      id: unit.id,
      name: unit.name,
      level: unit.level,
      region: unit.region,
      selected: selected ? 'yes' : 'no'
    },
    geometry
  }
}

function isArea(geometry: GeoJSON.Geometry | null | undefined): geometry is GeoJSON.Polygon | GeoJSON.MultiPolygon {
  return geometry?.type === 'Polygon' || geometry?.type === 'MultiPolygon'
}

function clamp(value: number, min: number, max: number) {
  return Math.min(max, Math.max(min, value))
}
