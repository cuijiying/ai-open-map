import { useEffect, useMemo, useState } from 'react'
import { Button } from 'antd'
import { matchAdminUnits } from '../adminMatch'
import { api, downloadExport, loadSession } from '../api'
import { useAssistantFeed } from '../assistantFeed'
import { ExportIntent, useExportSession } from '../exportSession'
import { LAYERS } from '../layers'
import { useMapSession } from '../store/mapSession'
import { AdminCatalog, AdminUnit, ExportPreview, ExportSample } from '../types'

interface Props {
  regions: string[]
  regionNames: Record<string, string>
  bbox: [number, number, number, number]
  visible: Record<string, boolean>
}

const handledExportIds = new Set<number>()

type Format = 'geojson' | 'shp' | 'kml'

const FORMATS: { id: Format; label: string }[] = [
  { id: 'geojson', label: 'GeoJSON' },
  { id: 'shp', label: 'Shapefile' },
  { id: 'kml', label: 'KML' }
]

function initialLayers(visible: Record<string, boolean>) {
  const picked = LAYERS.map((layer) => layer.id).filter((id) => visible[id])
  return picked.length > 0 ? picked : ['highway', 'building']
}

function formatBox(box: [number, number, number, number]) {
  return box.map((value) => value.toFixed(4)).join('，')
}

export default function ExportPanel({ regions, regionNames, bbox, visible }: Props) {
  const [layers, setLayers] = useState<string[]>(() => initialLayers(visible))
  const [format, setFormat] = useState<Format>('geojson')
  const [preview, setPreview] = useState<ExportPreview | null>(null)
  const [previewError, setPreviewError] = useState('')
  const [previewing, setPreviewing] = useState(false)
  const [catalogError, setCatalogError] = useState('')
  const [catalogLoading, setCatalogLoading] = useState(false)
  const [exporting, setExporting] = useState(false)
  const [exportError, setExportError] = useState('')
  const [downloaded, setDownloaded] = useState('')
  const intent = useExportSession((state) => state.intent)
  const scope = useExportSession((state) => state.scope)
  const setScope = useExportSession((state) => state.setScope)
  const adminIds = useExportSession((state) => state.adminIds)
  const setAdminIds = useExportSession((state) => state.setAdminIds)
  const catalog = useExportSession((state) => state.catalog)
  const setCatalog = useExportSession((state) => state.setCatalog)
  const exportBox = useExportSession((state) => state.box)
  const setSampleResult = useExportSession((state) => state.setSampleResult)
  const regionKey = regions.join(',')
  const layerKey = layers.join(',')
  const adminKey = adminIds.join(',')
  const liveBox = exportBox ?? bbox
  const liveKey = liveBox.map((value) => value.toFixed(5)).join(',')

  useEffect(() => {
    if (regions.length === 0) {
      setCatalog(null)
      setCatalogError('')
      setCatalogLoading(false)
      return
    }
    const controller = new AbortController()
    setCatalogLoading(true)
    api<AdminCatalog>(`/api/v1/geo/admins?regions=${encodeURIComponent(regionKey)}`, { signal: controller.signal })
      .then((data) => {
        setCatalog(data)
        setCatalogError('')
      })
      .catch((error: Error) => {
        if (error.name === 'AbortError') {
          return
        }
        setCatalog(null)
        setCatalogError(error.message)
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setCatalogLoading(false)
        }
      })
    return () => controller.abort()
  }, [regionKey, regions.length, setCatalog])

  useEffect(() => {
    if (!catalog) {
      return
    }
    const known = new Set(catalog.units.map((unit) => unit.id))
    const current = useExportSession.getState().adminIds
    const next = current.filter((id) => known.has(id))
    if (next.length !== current.length) {
      setAdminIds(next)
    }
    const city = catalog.levels.find((item) => item.code === 'city')
    const county = catalog.levels.find((item) => item.code === 'county')
    const level = useExportSession.getState().adminLevel
    if (level === 'city' && city && !city.available && county?.available) {
      useExportSession.getState().setAdminLevel('county')
    } else if (level === 'county' && county && !county.available && city?.available) {
      useExportSession.getState().setAdminLevel('city')
    }
  }, [catalog, setAdminIds])

  useEffect(() => {
    if (!intent || handledExportIds.has(intent.id)) {
      return
    }
    const wanted = intent.regionCodes?.length ? intent.regionCodes : regions
    const needsCatalog = intent.scope === 'admins' || (intent.adminNames?.length ?? 0) > 0
    if (needsCatalog) {
      if (catalogError && !catalog) {
        handledExportIds.add(intent.id)
        useAssistantFeed.getState().push(catalogError)
        return
      }
      const have = [...(catalog?.regions ?? [])].sort().join(',')
      const need = [...wanted].sort().join(',')
      if (!catalog || (wanted.length > 0 && have !== need)) {
        return
      }
    }
    handledExportIds.add(intent.id)
    void runExportIntent(intent, wanted)
  }, [catalog, catalogError, intent, regions])

  async function runExportIntent(nextIntent: ExportIntent, regionList: string[]) {
    const nextFormat = nextIntent.format ?? format
    const nextScope = nextIntent.scope ?? scope
    const nextLayers = nextIntent.layers?.length ? nextIntent.layers : layers
    if (nextIntent.format) {
      setFormat(nextIntent.format)
    }
    if (nextIntent.scope) {
      setScope(nextIntent.scope)
    }
    if (nextIntent.layers?.length) {
      setLayers(nextIntent.layers)
    }
    if (nextIntent.adminLevel) {
      useExportSession.getState().setAdminLevel(nextIntent.adminLevel)
    }
    if (nextIntent.draw) {
      useExportSession.getState().setScope('bbox')
      useExportSession.getState().setDraw(true)
    }
    let nextAdmins = adminIds
    if (nextIntent.adminNames?.length) {
      const matched = matchAdminUnits(catalog?.units ?? [], nextIntent.adminNames, nextIntent.adminLevel)
      if (matched.ids.length === 0) {
        useAssistantFeed.getState().push(`没有在已选省份里找到「${matched.missing.join('、') || nextIntent.adminNames.join('、')}」。请确认该省已经入库。`)
        return
      }
      if (matched.missing.length > 0) {
        useAssistantFeed.getState().push(`这些名称没有对上：${matched.missing.join('、')}。`)
      }
      nextAdmins = matched.ids
      setAdminIds(matched.ids)
      const unit = catalog?.units.find((item) => item.id === matched.ids[0])
      if (unit?.bbox && unit.bbox.length >= 4) {
        useMapSession.getState().fitBounds([[unit.bbox[0], unit.bbox[1]], [unit.bbox[2], unit.bbox[3]]])
      }
    }
    if (!nextIntent.run) {
      useAssistantFeed.getState().push(nextIntent.draw ? '请在地图上按住拖拽，框选导出范围。' : '已更新导出设置，还没有开始下载。')
      return
    }
    if (!loadSession()) {
      useAssistantFeed.getState().push('导出需要登录。正在打开登录页。')
      window.location.assign('/login')
      return
    }
    if (regionList.length === 0 || nextLayers.length === 0) {
      useAssistantFeed.getState().push('导出还缺省份或图层。')
      return
    }
    if (nextScope === 'admins' && nextAdmins.length === 0) {
      useAssistantFeed.getState().push('请先选定市或县。')
      return
    }
    setExporting(true)
    setExportError('')
    try {
      const box = useExportSession.getState().box ?? bbox
      const filename = await downloadExport({
        regions: regionList.join(','),
        layers: nextLayers,
        format: nextFormat,
        scope: nextScope,
        ...(nextScope === 'bbox' ? { minLon: box[0], minLat: box[1], maxLon: box[2], maxLat: box[3] } : {}),
        ...(nextScope === 'admins' ? { admins: nextAdmins } : {})
      })
      setDownloaded(filename)
      useAssistantFeed.getState().push(`导出已开始，文件 ${filename} 已下载。`)
    } catch (error) {
      const text = error instanceof Error ? error.message : '导出失败'
      setExportError(text)
      useAssistantFeed.getState().push(`导出没有完成：${text}`)
    } finally {
      setExporting(false)
    }
  }

  useEffect(() => {
    if (regions.length === 0 || layers.length === 0 || (scope === 'admins' && adminIds.length === 0)) {
      setPreview(null)
      setPreviewError('')
      setPreviewing(false)
      setSampleResult(null, 0, scope === 'admins' && adminIds.length === 0)
      return
    }
    if (scope === 'bbox' && !(liveBox[0] < liveBox[2] && liveBox[1] < liveBox[3])) {
      setPreview(null)
      setPreviewError('视野范围无效')
      setPreviewing(false)
      setSampleResult(null, 0, true)
      return
    }
    setSampleResult(null, 0, false)
    const controller = new AbortController()
    const timer = window.setTimeout(() => {
      const params = new URLSearchParams()
      params.set('regions', regionKey)
      params.set('layers', layerKey)
      params.set('scope', scope)
      if (scope === 'bbox') {
        params.set('minLon', String(liveBox[0]))
        params.set('minLat', String(liveBox[1]))
        params.set('maxLon', String(liveBox[2]))
        params.set('maxLat', String(liveBox[3]))
      }
      if (scope === 'admins') {
        params.set('admins', adminKey)
      }
      const query = params.toString()
      setPreviewing(true)
      api<ExportPreview>(`/api/v1/geo/export/preview?${query}`, { signal: controller.signal })
        .then(async (data) => {
          setPreview(data)
          setPreviewError('')
          if (data.total <= 0) {
            setSampleResult({ type: 'FeatureCollection', features: [] }, 0, true)
            return
          }
          const sample = await api<ExportSample>(`/api/v1/geo/export/sample?${query}`, { signal: controller.signal })
          setSampleResult(sample.geojson, sample.total, true)
        })
        .catch((error: Error) => {
          if (error.name === 'AbortError') {
            return
          }
          setPreview(null)
          setPreviewError(error.message)
          setSampleResult(null, 0, true)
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
  }, [adminIds.length, adminKey, layerKey, layers.length, liveBox, liveKey, regionKey, regions.length, scope, setSampleResult])

  const summary = useMemo(() => {
    if (regions.length === 0) {
      return '请先在上方选择要显示的省份。导出只会包含这些省的数据。'
    }
    if (layers.length === 0) {
      return '请至少选择一个图层。'
    }
    if (scope === 'admins' && adminIds.length === 0) {
      return '请选择市或县。可以搜索，也可以直接点地图上的区划。'
    }
    if (previewError) {
      return previewError
    }
    if (!preview) {
      return previewing ? '正在统计当前范围…' : ''
    }
    const where = preview.scopeLabel ? `${preview.scopeLabel}：` : ''
    const parts = preview.layers.map((item) => `${item.label} ${item.count.toLocaleString('zh-CN')} 条`)
    if (preview.exceedsLimit) {
      const advice = preview.scope === 'bbox'
        ? '请缩小矩形或减少图层。'
        : preview.scope === 'admins'
          ? '请减少市县或图层。'
          : '请改用当前视野、市县，或减少图层。'
      return `${where}${parts.join('，')}。约 ${preview.total.toLocaleString('zh-CN')} 条，超过单次上限 ${preview.limit.toLocaleString('zh-CN')}。${advice}`
    }
    if (preview.total === 0) {
      return `${where}没有可导出的要素，不会生成空文件。`
    }
    const empty = preview.layers.filter((item) => item.empty).map((item) => item.label)
    const emptyNote = empty.length > 0 ? ` ${empty.join('、')}没有要素，会在说明里注明。` : ''
    const drawn = preview.total > 200 ? ' 地图上只预览前 200 条。' : ' 地图上的彩色要素就是将要导出的内容。'
    return `${where}${parts.join('，')}。坐标系 ${preview.crs}。${emptyNote}${drawn}`
  }, [adminIds.length, layers.length, preview, previewError, previewing, regions.length, scope])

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
        ...(scope === 'bbox' ? { minLon: liveBox[0], minLat: liveBox[1], maxLon: liveBox[2], maxLat: liveBox[3] } : {}),
        ...(scope === 'admins' ? { admins: adminIds } : {})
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
    || (scope === 'admins' && adminIds.length === 0)
    || !preview
    || preview.total === 0
    || preview.exceedsLimit
    || !!previewError

  const provinceNames = regions.map((code) => regionNames[code] || code).join('、')

  return (
    <section className="panel">
      <div className="panel-title">
        <span>导出数据</span>
        <Button type="primary" size="small" loading={exporting} disabled={blocked || exporting} onClick={startExport}>
          导出
        </Button>
      </div>
      <p className="hint">
        按已选省份、市县或当前视野导出。市和县来自已入库的行政区划面（市为 admin_level 5 和 6，县为 7），按相交筛选，不把几何裁到边界上。单次最多 5 万条，坐标系为 WGS84（EPSG:4326）。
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
        <button type="button" className={scope === 'regions' ? 'chip on' : 'chip'} aria-pressed={scope === 'regions'} onClick={() => setScope('regions')}>
          已选省份
        </button>
        <button type="button" className={scope === 'admins' ? 'chip on' : 'chip'} aria-pressed={scope === 'admins'} onClick={() => setScope('admins')}>
          市县
        </button>
        <button type="button" className={scope === 'bbox' ? 'chip on' : 'chip'} aria-pressed={scope === 'bbox'} onClick={() => setScope('bbox')}>
          当前视野
        </button>
      </div>
      {scope === 'regions' ? (
        <p className="hint">
          将导出{provinceNames || '已选省份'}里已发布的数据。
          {catalog?.levels.find((item) => item.code === 'province')?.note ? ` ${catalog.levels.find((item) => item.code === 'province')?.note}` : ''}
        </p>
      ) : null}
      {scope === 'bbox' ? <BBoxEditor bbox={bbox} /> : null}
      {scope === 'admins' ? (
        <AdminPicker
          catalog={catalog}
          loading={catalogLoading}
          error={catalogError}
          multipleProvinces={regions.length > 1}
        />
      ) : null}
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

function BBoxEditor({ bbox }: { bbox: [number, number, number, number] }) {
  const box = useExportSession((state) => state.box)
  const draw = useExportSession((state) => state.draw)
  const setBox = useExportSession((state) => state.setBox)
  const setDraw = useExportSession((state) => state.setDraw)
  return (
    <>
      <div className="quick" role="group" aria-label="视野矩形">
        <button type="button" className={box ? 'chip' : 'chip on'} aria-pressed={!box} onClick={() => { setBox(null); setDraw(false) }}>
          使用当前视野
        </button>
        <button type="button" className={draw ? 'chip on' : 'chip'} aria-pressed={draw} onClick={() => setDraw(!draw)}>
          {draw ? '取消框选' : '在地图上框选'}
        </button>
      </div>
      <p className="hint">
        {box
          ? `自定义矩形：${formatBox(box)}。拖动矩形可移动，拖动四角可调整。`
          : `跟随当前视野：${formatBox(bbox)}。框选之后，矩形不再跟着地图移动。`}
      </p>
      {draw ? <p className="hint">在地图上按住拖拽，画出导出范围。按 Esc 取消。</p> : null}
    </>
  )
}

function AdminPicker({
  catalog,
  loading,
  error,
  multipleProvinces
}: {
  catalog: AdminCatalog | null
  loading: boolean
  error: string
  multipleProvinces: boolean
}) {
  const adminIds = useExportSession((state) => state.adminIds)
  const toggleAdmin = useExportSession((state) => state.toggleAdmin)
  const setAdminIds = useExportSession((state) => state.setAdminIds)
  const level = useExportSession((state) => state.adminLevel)
  const setLevel = useExportSession((state) => state.setAdminLevel)
  const fitBounds = useMapSession((state) => state.fitBounds)
  const [keyword, setKeyword] = useState('')
  const [parentId, setParentId] = useState('')
  const [pickError, setPickError] = useState('')
  const units = catalog?.units ?? []
  const cityLevel = catalog?.levels.find((item) => item.code === 'city')
  const countyLevel = catalog?.levels.find((item) => item.code === 'county')
  const cities = units.filter((unit) => unit.level === 'city')
  const orphans = units.some((unit) => unit.level === 'county' && !unit.parentId)

  const shown = units.filter((unit) => {
    if (unit.level === 'province') {
      return false
    }
    if (level !== 'all' && unit.level !== level) {
      return false
    }
    if ((level === 'county' || level === 'all') && parentId === '__none__' && unit.parentId) {
      return false
    }
    if ((level === 'county' || level === 'all') && parentId && parentId !== '__none__' && unit.parentId !== parentId) {
      return false
    }
    const query = keyword.trim().toLowerCase()
    if (query && !`${unit.name} ${unit.regionName}`.toLowerCase().includes(query)) {
      return false
    }
    return true
  })

  const selected = units.filter((unit) => adminIds.includes(unit.id) && unit.level !== 'province')
  const selectedText = selected.length === 0
    ? '还没有选择市县'
    : selected.length > 8
      ? `已选 ${selected.slice(0, 8).map((unit) => unit.name).join('、')} 等 ${selected.length} 个`
      : `已选 ${selected.map((unit) => unit.name).join('、')}`

  function selectShown() {
    const extra = shown.map((unit) => unit.id).filter((id) => !adminIds.includes(id))
    const next = [...adminIds, ...extra]
    if (next.length > 300) {
      setPickError('一次最多选择 300 个市县')
      return
    }
    setPickError('')
    setAdminIds(next)
  }

  function clearShown() {
    const ids = new Set(shown.map((unit) => unit.id))
    setAdminIds(adminIds.filter((id) => !ids.has(id)))
    setPickError('')
  }

  function locate(unit: AdminUnit) {
    if (!unit.bbox || unit.bbox.length < 4) {
      return
    }
    fitBounds([[unit.bbox[0], unit.bbox[1]], [unit.bbox[2], unit.bbox[3]]])
  }

  const activeNote = level === 'city'
    ? cityLevel?.note
    : level === 'county'
      ? countyLevel?.note
      : [cityLevel?.note, countyLevel?.note].filter(Boolean).join(' ')

  return (
    <>
      <input
        className="share-filter"
        value={keyword}
        placeholder="搜索市或县，例如合肥"
        aria-label="搜索市或县"
        autoComplete="off"
        onChange={(event) => setKeyword(event.target.value)}
      />
      <div className="quick" role="group" aria-label="区划级别">
        <button type="button" className={level === 'city' ? 'chip on' : 'chip'} aria-pressed={level === 'city'} disabled={!cityLevel?.available} onClick={() => setLevel('city')}>
          市{cityLevel ? ` ${cityLevel.count}` : ''}
        </button>
        <button type="button" className={level === 'county' ? 'chip on' : 'chip'} aria-pressed={level === 'county'} disabled={!countyLevel?.available} onClick={() => setLevel('county')}>
          县{countyLevel ? ` ${countyLevel.count}` : ''}
        </button>
        <button type="button" className={level === 'all' ? 'chip on' : 'chip'} aria-pressed={level === 'all'} disabled={!cityLevel?.available && !countyLevel?.available} onClick={() => setLevel('all')}>
          全部
        </button>
      </div>
      {level !== 'city' && cities.length > 0 ? (
        <select className="share-filter" aria-label="所属市" value={parentId} onChange={(event) => setParentId(event.target.value)}>
          <option value="">全部所属市</option>
          {cities.map((city) => <option key={city.id} value={city.id}>{city.name}</option>)}
          {orphans ? <option value="__none__">未归入市</option> : null}
        </select>
      ) : null}
      <div className="quick" role="group" aria-label="市县选择操作">
        <button type="button" className="chip" onClick={selectShown} disabled={shown.length === 0}>全选当前</button>
        <button type="button" className="chip" onClick={clearShown} disabled={shown.length === 0}>清空当前</button>
      </div>
      {loading ? <p className="hint">正在读取市、县区划…</p> : null}
      {error ? <p className="hint log-error">{error}</p> : null}
      {activeNote ? <p className="hint">{activeNote}</p> : null}
      {!loading && !error && shown.length === 0 ? <p className="hint">没有匹配的市县。</p> : null}
      {shown.length > 0 ? (
        <div className="admin-list" role="listbox" aria-label="市县列表" aria-multiselectable="true">
          {shown.map((unit) => {
            const on = adminIds.includes(unit.id)
            return (
              <div key={unit.id} className={on ? 'admin-row on' : 'admin-row'}>
                <button type="button" className="admin-name" aria-pressed={on} onClick={() => { setPickError(''); toggleAdmin(unit.id) }}>
                  {unit.name}
                </button>
                <span>{unit.levelLabel}{multipleProvinces ? ` · ${unit.regionName}` : ''}</span>
                <button type="button" className="locate" disabled={!unit.bbox} onClick={() => locate(unit)}>定位</button>
              </div>
            )
          })}
        </div>
      ) : null}
      <p className="hint">{selectedText}。点击地图上的区划也可以增删。</p>
      {pickError ? <p className="hint log-error">{pickError}</p> : null}
    </>
  )
}
