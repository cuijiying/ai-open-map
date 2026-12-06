import { useEffect, useMemo, useState } from 'react'
import { Button } from 'antd'
import { api, downloadExport } from '../api'
import { LAYERS } from '../layers'
import { ExportPreview } from '../types'

interface Props {
  regions: string[]
  bbox: [number, number, number, number]
  visible: Record<string, boolean>
}

type Format = 'geojson' | 'shp' | 'kml'
type Scope = 'regions' | 'bbox'

const FORMATS: { id: Format; label: string }[] = [
  { id: 'geojson', label: 'GeoJSON' },
  { id: 'shp', label: 'Shapefile' },
  { id: 'kml', label: 'KML' }
]

function initialLayers(visible: Record<string, boolean>) {
  const picked = LAYERS.map((layer) => layer.id).filter((id) => visible[id])
  return picked.length > 0 ? picked : ['highway', 'building']
}

export default function ExportPanel({ regions, bbox, visible }: Props) {
  const [layers, setLayers] = useState<string[]>(() => initialLayers(visible))
  const [format, setFormat] = useState<Format>('geojson')
  const [scope, setScope] = useState<Scope>('bbox')
  const [preview, setPreview] = useState<ExportPreview | null>(null)
  const [previewError, setPreviewError] = useState('')
  const [previewing, setPreviewing] = useState(false)
  const [exporting, setExporting] = useState(false)
  const [exportError, setExportError] = useState('')
  const [downloaded, setDownloaded] = useState('')
  const regionKey = regions.join(',')
  const layerKey = layers.join(',')
  const bboxKey = bbox.map((value) => value.toFixed(5)).join(',')

  useEffect(() => {
    if (regions.length === 0 || layers.length === 0) {
      setPreview(null)
      setPreviewError('')
      setPreviewing(false)
      return
    }
    const controller = new AbortController()
    const timer = window.setTimeout(() => {
      const params = new URLSearchParams()
      params.set('regions', regionKey)
      params.set('layers', layerKey)
      params.set('scope', scope)
      if (scope === 'bbox') {
        params.set('minLon', String(bbox[0]))
        params.set('minLat', String(bbox[1]))
        params.set('maxLon', String(bbox[2]))
        params.set('maxLat', String(bbox[3]))
      }
      setPreviewing(true)
      api<ExportPreview>(`/api/v1/geo/export/preview?${params.toString()}`, { signal: controller.signal })
        .then((data) => {
          setPreview(data)
          setPreviewError('')
        })
        .catch((error: Error) => {
          if (error.name === 'AbortError') {
            return
          }
          setPreview(null)
          setPreviewError(error.message)
        })
        .finally(() => {
          if (!controller.signal.aborted) {
            setPreviewing(false)
          }
        })
    }, 400)
    return () => {
      window.clearTimeout(timer)
      controller.abort()
    }
  }, [bbox, bboxKey, layerKey, layers.length, regionKey, regions.length, scope])

  const summary = useMemo(() => {
    if (regions.length === 0) {
      return '请先在上方选择要显示的省份。导出只会包含这些省的数据。'
    }
    if (layers.length === 0) {
      return '请至少选择一个图层。'
    }
    if (previewError) {
      return previewError
    }
    if (!preview) {
      return previewing ? '正在统计当前范围…' : ''
    }
    const parts = preview.layers.map((item) => `${item.label} ${item.count.toLocaleString('zh-CN')} 条`)
    if (preview.exceedsLimit) {
      return `${parts.join('，')}。约 ${preview.total.toLocaleString('zh-CN')} 条，超过单次上限 ${preview.limit.toLocaleString('zh-CN')}。请放大地图或减少图层。`
    }
    if (preview.total === 0) {
      return '当前范围内没有可导出的要素，不会生成空文件。'
    }
    const empty = preview.layers.filter((item) => item.empty).map((item) => item.label)
    const emptyNote = empty.length > 0 ? ` ${empty.join('、')}没有要素，会在说明里注明。` : ''
    return `${parts.join('，')}。坐标系 ${preview.crs}。${emptyNote}`
  }, [layers.length, preview, previewError, previewing, regions.length])

  function toggleLayer(id: string) {
    setLayers((current) => current.includes(id) ? current.filter((item) => item !== id) : [...current, id])
    setExportError('')
    setDownloaded('')
  }

  async function startExport() {
    setExporting(true)
    setExportError('')
    try {
      const filename = await downloadExport({
        regions: regionKey,
        layers,
        format,
        scope,
        ...(scope === 'bbox' ? { minLon: bbox[0], minLat: bbox[1], maxLon: bbox[2], maxLat: bbox[3] } : {})
      })
      setDownloaded(filename)
    } catch (error) {
      setExportError(error instanceof Error ? error.message : '导出失败')
    } finally {
      setExporting(false)
    }
  }

  const blocked = regions.length === 0
    || layers.length === 0
    || !preview
    || preview.total === 0
    || preview.exceedsLimit
    || !!previewError

  return (
    <section className="panel">
      <div className="panel-title">
        <span>导出数据</span>
        <Button type="primary" size="small" loading={exporting} disabled={blocked || exporting} onClick={startExport}>
          导出
        </Button>
      </div>
      <p className="hint">
        按已选省份导出道路、建筑等图层。可选当前视野，避免一次拉出整省。单次最多 5 万条，坐标系为 WGS84（EPSG:4326）。
      </p>
      <div className="quick" role="group" aria-label="导出图层">
        {LAYERS.map((layer) => (
          <button
            key={layer.id}
            type="button"
            className={layers.includes(layer.id) ? 'chip on' : 'chip'}
            aria-pressed={layers.includes(layer.id)}
            onClick={() => toggleLayer(layer.id)}
          >
            {layer.label}
          </button>
        ))}
      </div>
      <div className="quick" role="group" aria-label="导出格式">
        {FORMATS.map((item) => (
          <button
            key={item.id}
            type="button"
            className={format === item.id ? 'chip on' : 'chip'}
            aria-pressed={format === item.id}
            onClick={() => setFormat(item.id)}
          >
            {item.label}
          </button>
        ))}
      </div>
      <div className="quick" role="group" aria-label="导出范围">
        <button type="button" className={scope === 'bbox' ? 'chip on' : 'chip'} aria-pressed={scope === 'bbox'} onClick={() => setScope('bbox')}>
          当前视野
        </button>
        <button type="button" className={scope === 'regions' ? 'chip on' : 'chip'} aria-pressed={scope === 'regions'} onClick={() => setScope('regions')}>
          已选省份
        </button>
      </div>
      <p className="hint">{summary}</p>
      {exporting ? <p className="hint">正在生成文件，数据较多时请稍候…</p> : null}
      {downloaded && !exporting ? <p className="hint">已下载 {downloaded}</p> : null}
      {exportError ? <p className="hint log-error">{exportError}</p> : null}
      {format === 'shp' ? (
        <p className="hint export-note">
          Shapefile 打包成 zip，内含 shp、shx、dbf、prj。同一图层的点和线会拆成多个文件。属性名最长 10 个字符。
        </p>
      ) : null}
    </section>
  )
}
