import { useEffect, useRef } from 'react'
import maplibregl, { GeoJSONSource, Map, MapMouseEvent, VectorTileSource } from 'maplibre-gl'
import 'maplibre-gl/dist/maplibre-gl.css'
import { authHeader } from '../api'
import { useExportSession } from '../exportSession'
import { adminCollection, boxCollection, emptyFeatures, exportLegend, frameBox, hitBox, normalizeBox, resizeBox, shiftBox } from '../exportOverlay'
import { LAYERS } from '../layers'
import { applyLayerState, interactiveLayerIds, overlayLayers, rememberBasemap, syncOverlayStyle } from '../mapPaint'
import { attributionOf, featureCaption, maxzoomOf, ResolvedStyle, tilesOf } from '../mapStyle'
import { MarkerPoint } from '../types'

interface Props {
  visible: Record<string, boolean>
  filters: Record<string, string[] | undefined>
  markers: MarkerPoint[]
  regions: string[]
  regionNames: Record<string, string>
  notice?: string
  tileRevision: number
  flyToken: number
  bounds: [[number, number], [number, number]] | null
  boundsToken: number
  center: [number, number]
  zoom: number
  style: ResolvedStyle
  onBounds: (bbox: [number, number, number, number]) => void
  onToggleRegion?: (code: string) => void
}

const LAYER_COLOR: maplibregl.ExpressionSpecification = [
  'match', ['get', 'layer'],
  'landuse', '#b7d7a8',
  'water', '#7eb6d6',
  'building', '#f3e6c8',
  'waterway', '#3d8ebf',
  'railway', '#d1d5db',
  'highway', '#fb923c',
  'boundary', '#c4b5fd',
  'poi', '#fb7185',
  'place', '#f8fafc',
  '#7ee7ff'
]

interface DragState {
  kind: 'new' | 'move' | 'resize'
  ax: number
  ay: number
  box: [number, number, number, number] | null
  corner: 'sw' | 'se' | 'ne' | 'nw' | null
  moved: boolean
  preview: [number, number, number, number] | null
}

export default function MapView({
  visible, filters, markers, regions, regionNames, notice, tileRevision, flyToken, bounds, boundsToken, center, zoom, style, onBounds, onToggleRegion
}: Props) {
  const container = useRef<HTMLDivElement>(null)
  const mapRef = useRef<Map | null>(null)
  const ready = useRef(false)
  const visibleRef = useRef(visible)
  const filtersRef = useRef(filters)
  const onBoundsRef = useRef(onBounds)
  const onToggleRegionRef = useRef(onToggleRegion)
  const regionsRef = useRef(regions)
  const regionNamesRef = useRef(regionNames)
  const revisionRef = useRef(tileRevision)
  const styleRef = useRef(style)
  const dragRef = useRef<DragState | null>(null)
  const suppressClick = useRef(false)
  const exportState = useExportSession()
  visibleRef.current = visible
  filtersRef.current = filters
  onBoundsRef.current = onBounds
  onToggleRegionRef.current = onToggleRegion
  regionsRef.current = regions
  regionNamesRef.current = regionNames
  revisionRef.current = tileRevision
  styleRef.current = style

  useEffect(() => {
    if (!container.current || mapRef.current) {
      return
    }
    const initial = styleRef.current
    const basemap = initial.basemap === 'none' ? 'light' : initial.basemap
    const map = new maplibregl.Map({
      container: container.current,
      center,
      zoom,
      transformRequest: (url, resourceType) => {
        if (resourceType === 'Tile' && url.includes('/api/v1/')) {
          return { url, headers: authHeader() }
        }
        return { url }
      },
      attributionControl: false,
      localIdeographFontFamily: "'Microsoft YaHei', 'PingFang SC', sans-serif",
      style: {
        version: 8,
        glyphs: 'https://demotiles.maplibre.org/font/{fontstack}/{range}.pbf',
        sources: {
          basemap: {
            type: 'raster',
            tiles: tilesOf(basemap),
            tileSize: 256,
            maxzoom: maxzoomOf(basemap)
          }
        },
        layers: [
          { id: 'background', type: 'background', paint: { 'background-color': initial.tokens.background } },
          {
            id: 'basemap',
            type: 'raster',
            source: 'basemap',
            layout: { visibility: initial.basemap === 'none' ? 'none' : 'visible' }
          }
        ]
      }
    })
    rememberBasemap(map, initial.basemap)
    map.addControl(new maplibregl.NavigationControl(), 'top-right')
    map.addControl(new maplibregl.ScaleControl({ unit: 'metric' }), 'bottom-left')
    const paintBox = (box: [number, number, number, number] | null) => {
      const source = map.getSource('export-bbox')
      if (source instanceof GeoJSONSource) {
        source.setData(boxCollection(box))
      }
    }
    const finishDrag = () => {
      const drag = dragRef.current
      if (!drag) {
        return
      }
      dragRef.current = null
      map.dragPan.enable()
      if (drag.moved) {
        suppressClick.current = true
      }
      const committed = drag.preview ? normalizeBox(drag.preview[0], drag.preview[1], drag.preview[2], drag.preview[3]) : null
      if (committed) {
        const session = useExportSession.getState()
        session.setBox(committed)
        session.setDraw(false)
        return
      }
      const session = useExportSession.getState()
      paintBox(session.active && session.scope === 'bbox' ? session.box : null)
    }
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') {
        return
      }
      if (dragRef.current) {
        dragRef.current = null
        map.dragPan.enable()
        suppressClick.current = true
        const session = useExportSession.getState()
        paintBox(session.active && session.scope === 'bbox' ? session.box : null)
      }
      if (useExportSession.getState().draw) {
        useExportSession.getState().setDraw(false)
      }
    }
    map.on('load', () => {
      for (const layer of LAYERS) {
        map.addSource(layer.id, {
          type: 'vector',
          tiles: [tileUrl(regionsRef.current, layer.id, revisionRef.current)],
          minzoom: layer.minzoom,
          maxzoom: 16
        })
      }
      for (const spec of overlayLayers(styleRef.current)) {
        map.addLayer(spec)
      }
      addExportLayers(map)
      map.addSource('markers', { type: 'geojson', data: emptyCollection() })
      map.addLayer({
        id: 'markers',
        type: 'circle',
        source: 'markers',
        paint: {
          'circle-radius': 7,
          'circle-color': styleRef.current.tokens.marker,
          'circle-stroke-width': 2,
          'circle-stroke-color': styleRef.current.tokens.markerStroke
        }
      })
      ready.current = true
      syncOverlayStyle(map, styleRef.current)
      applyLayerState(map, visibleRef.current, filtersRef.current, styleRef.current.labels)
      syncExport(map, false)
      for (const id of [...interactiveLayerIds(), 'markers', 'export-admin-fill', 'export-admin-line']) {
        map.on('mouseenter', id, () => {
          if (useExportSession.getState().draw) {
            map.getCanvas().style.cursor = 'crosshair'
            return
          }
          map.getCanvas().style.cursor = 'pointer'
        })
        map.on('mouseleave', id, () => {
          map.getCanvas().style.cursor = useExportSession.getState().draw ? 'crosshair' : ''
        })
      }
    })
    map.on('mousedown', (event) => onExportMouseDown(map, event, dragRef))
    map.on('mousemove', (event) => {
      const drag = dragRef.current
      if (!drag) {
        return
      }
      drag.moved = true
      const lng = event.lngLat.lng
      const lat = event.lngLat.lat
      let next: [number, number, number, number] | null = null
      if (drag.kind === 'new') {
        next = frameBox(drag.ax, drag.ay, lng, lat)
      } else if (drag.kind === 'move' && drag.box) {
        next = shiftBox(drag.box, lng - drag.ax, lat - drag.ay)
      } else if (drag.kind === 'resize' && drag.box && drag.corner) {
        next = resizeBox(drag.box, drag.corner, lng, lat)
      }
      if (!next) {
        return
      }
      drag.preview = next
      paintBox(next)
    })
    map.on('moveend', () => {
      const box = map.getBounds()
      onBoundsRef.current([box.getWest(), box.getSouth(), box.getEast(), box.getNorth()])
    })
    map.on('click', (event) => {
      if (suppressClick.current) {
        suppressClick.current = false
        return
      }
      const features = map.queryRenderedFeatures(event.point)
      const session = useExportSession.getState()
      const admin = features.find((feature) => feature.source === 'export-admins')
      if (session.active && admin) {
        const level = String(admin.properties?.level || '')
        const id = String(admin.properties?.id || '')
        const region = String(admin.properties?.region || '')
        if (session.scope === 'regions' && level === 'province' && region) {
          onToggleRegionRef.current?.(region)
          return
        }
        if (session.scope === 'admins' && id && level !== 'province') {
          session.toggleAdmin(id)
          return
        }
      }
      const sample = features.find((feature) => feature.source === 'export-sample')
      if (session.active && sample) {
        const props = sample.properties ?? {}
        const name = String(props.name || '未命名')
        const caption = ['预览', String(props.layer_name || props.layer || '')].filter(Boolean).join(' · ')
        popup(map, event.lngLat, name, caption)
        return
      }
      const feature = features.find((item) => item.source !== 'basemap'
        && item.source !== 'export-admins'
        && item.source !== 'export-bbox'
        && item.source !== 'export-sample'
        && item.layer?.id !== 'background')
      if (!feature) {
        return
      }
      const props = feature.properties ?? {}
      const source = String(feature.sourceLayer || feature.source || '')
      const name = String(props.name || '未命名')
      const province = regionNamesRef.current[String(props.region || '')] || ''
      const caption = [featureCaption(source, String(props.subtype || '')), province].filter(Boolean).join(' · ')
      popup(map, event.lngLat, name, caption)
    })
    window.addEventListener('mouseup', finishDrag)
    window.addEventListener('keydown', onKey)
    mapRef.current = map
    return () => {
      window.removeEventListener('mouseup', finishDrag)
      window.removeEventListener('keydown', onKey)
      dragRef.current = null
      map.remove()
      mapRef.current = null
      ready.current = false
    }
  }, [])

  useEffect(() => {
    const map = mapRef.current
    if (!map || !ready.current) {
      return
    }
    syncOverlayStyle(map, style)
    applyLayerState(map, visibleRef.current, filtersRef.current, style.labels)
  }, [style])

  useEffect(() => {
    const map = mapRef.current
    if (!map || !ready.current) {
      return
    }
    applyLayerState(map, visible, filters, styleRef.current.labels)
  }, [visible, filters])

  useEffect(() => {
    const map = mapRef.current
    if (!map || !ready.current) {
      return
    }
    for (const layer of LAYERS) {
      const source = map.getSource(layer.id)
      if (source instanceof VectorTileSource) {
        source.setTiles([tileUrl(regions, layer.id, tileRevision)])
      }
    }
  }, [regions, tileRevision])

  useEffect(() => {
    const map = mapRef.current
    if (!map) {
      return
    }
    map.flyTo({ center, zoom, essential: true })
  }, [flyToken])

  useEffect(() => {
    const map = mapRef.current
    if (!map || !bounds) {
      return
    }
    map.fitBounds(bounds, { padding: 48, maxZoom: 12, duration: 700 })
  }, [boundsToken])

  useEffect(() => {
    const map = mapRef.current
    const source = map?.getSource('markers')
    if (!(source instanceof GeoJSONSource)) {
      return
    }
    source.setData({
      type: 'FeatureCollection',
      features: markers.map((point) => ({
        type: 'Feature',
        properties: { name: point.name ?? '' },
        geometry: { type: 'Point', coordinates: [point.lon, point.lat] }
      }))
    })
  }, [markers])

  useEffect(() => {
    const map = mapRef.current
    if (!map || !ready.current) {
      return
    }
    syncExport(map, dragRef.current != null)
    map.getCanvas().style.cursor = exportState.draw ? 'crosshair' : ''
  }, [exportState])

  const legend = exportLegend(exportState)

  return (
    <div className={`map-root${exportState.draw ? ' map-drawing' : ''}`}>
      <div ref={container} className="map-canvas" />
      {notice ? <div className="map-notice">{notice}</div> : null}
      {legend ? <div className="export-legend">{legend}</div> : null}
      <div className="map-attrib">{attributionOf(style.basemap)}</div>
    </div>
  )
}

function onExportMouseDown(map: Map, event: MapMouseEvent, dragRef: { current: DragState | null }) {
  const session = useExportSession.getState()
  if (!session.active || session.scope !== 'bbox' || event.originalEvent.button !== 0) {
    return
  }
  if (session.draw) {
    event.preventDefault()
    map.dragPan.disable()
    dragRef.current = {
      kind: 'new',
      ax: event.lngLat.lng,
      ay: event.lngLat.lat,
      box: null,
      corner: null,
      moved: false,
      preview: null
    }
    return
  }
  if (!session.box) {
    return
  }
  const hit = hitBox(event.point, session.box, (lngLat) => map.project(lngLat))
  if (!hit) {
    return
  }
  event.preventDefault()
  map.dragPan.disable()
  dragRef.current = {
    kind: hit === 'inside' ? 'move' : 'resize',
    ax: event.lngLat.lng,
    ay: event.lngLat.lat,
    box: session.box,
    corner: hit === 'inside' ? null : hit,
    moved: false,
    preview: session.box
  }
}

function syncExport(map: Map, dragging: boolean) {
  const state = useExportSession.getState()
  const admins = map.getSource('export-admins')
  if (admins instanceof GeoJSONSource) {
    admins.setData(adminCollection({
      active: state.active,
      scope: state.scope,
      adminLevel: state.adminLevel,
      adminIds: state.adminIds,
      units: state.catalog?.units
    }))
  }
  const sample = map.getSource('export-sample')
  if (sample instanceof GeoJSONSource) {
    sample.setData(state.active && state.sample ? state.sample : emptyFeatures())
  }
  if (!dragging) {
    const bbox = map.getSource('export-bbox')
    if (bbox instanceof GeoJSONSource) {
      const box = state.active && state.scope === 'bbox' ? state.box : null
      bbox.setData(boxCollection(box))
    }
  }
}

function addExportLayers(map: Map) {
  map.addSource('export-sample', { type: 'geojson', data: emptyFeatures() })
  map.addSource('export-bbox', { type: 'geojson', data: emptyFeatures() })
  map.addSource('export-admins', { type: 'geojson', data: emptyFeatures() })
  map.addLayer({
    id: 'export-sample-fill',
    type: 'fill',
    source: 'export-sample',
    filter: ['in', ['geometry-type'], ['literal', ['Polygon', 'MultiPolygon']]],
    paint: { 'fill-color': LAYER_COLOR, 'fill-opacity': 0.55 }
  })
  map.addLayer({
    id: 'export-sample-line',
    type: 'line',
    source: 'export-sample',
    filter: ['in', ['geometry-type'], ['literal', ['LineString', 'MultiLineString', 'Polygon', 'MultiPolygon']]],
    paint: { 'line-color': LAYER_COLOR, 'line-width': 2.4 }
  })
  map.addLayer({
    id: 'export-sample-circle',
    type: 'circle',
    source: 'export-sample',
    filter: ['in', ['geometry-type'], ['literal', ['Point', 'MultiPoint']]],
    paint: {
      'circle-radius': 5,
      'circle-color': LAYER_COLOR,
      'circle-stroke-width': 1.5,
      'circle-stroke-color': '#071018'
    }
  })
  map.addLayer({
    id: 'export-bbox-fill',
    type: 'fill',
    source: 'export-bbox',
    paint: { 'fill-color': '#7ee7ff', 'fill-opacity': 0.14 }
  })
  map.addLayer({
    id: 'export-bbox-line',
    type: 'line',
    source: 'export-bbox',
    paint: { 'line-color': '#7ee7ff', 'line-width': 2, 'line-dasharray': [1.2, 0.8] }
  })
  map.addLayer({
    id: 'export-admin-fill',
    type: 'fill',
    source: 'export-admins',
    paint: {
      'fill-color': ['case', ['==', ['get', 'selected'], 'yes'], '#7ee7ff', '#a78bfa'],
      'fill-opacity': ['case', ['==', ['get', 'selected'], 'yes'], 0.38, 0.16]
    }
  })
  map.addLayer({
    id: 'export-admin-line',
    type: 'line',
    source: 'export-admins',
    paint: {
      'line-color': ['case', ['==', ['get', 'selected'], 'yes'], '#7ee7ff', '#ddd6fe'],
      'line-width': ['case', ['==', ['get', 'selected'], 'yes'], 2.6, 1.15]
    }
  })
}

function popup(map: Map, lngLat: maplibregl.LngLat, name: string, caption: string) {
  new maplibregl.Popup({ closeButton: true, maxWidth: '280px' })
    .setLngLat(lngLat)
    .setHTML(`<div class="map-popup"><div class="map-popup-name">${escapeHtml(name)}</div><div class="map-popup-meta">${escapeHtml(caption)}</div></div>`)
    .addTo(map)
}

function tileUrl(regions: string[], layer: string, revision: number) {
  const codes = [...new Set(regions.filter(Boolean))].sort()
  const value = codes.length === 0 ? 'none' : codes.join(',')
  return `${window.location.origin}/api/v1/tiles/${layer}/{z}/{x}/{y}.pbf?regions=${encodeURIComponent(value)}&v=${revision}`
}

function emptyCollection() {
  return { type: 'FeatureCollection' as const, features: [] as GeoJSON.Feature[] }
}

function escapeHtml(value: string) {
  return value.replace(/[&<>"']/g, (char) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[char] ?? char))
}
