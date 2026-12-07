import { useEffect, useMemo, useState } from 'react'
import { Button } from 'antd'
import { useAssistantFeed } from '../assistantFeed'
import { createTileShare, loadSession, TileShareLink } from '../api'
import { LAYERS } from '../layers'
import { ShareIntent, useShareSession } from '../shareSession'

interface Props {
  regions: string[]
  bbox: [number, number, number, number]
  visible: Record<string, boolean>
}

const handledShareIds = new Set<number>()

type Scope = 'regions' | 'bbox'
type Days = 7 | 30 | 90

const DAY_OPTIONS: { id: Days; label: string }[] = [
  { id: 7, label: '7 天' },
  { id: 30, label: '30 天' },
  { id: 90, label: '90 天' }
]

function initialLayers(visible: Record<string, boolean>) {
  const picked = LAYERS.map((layer) => layer.id).filter((id) => visible[id])
  return picked.length > 0 ? picked : ['highway', 'building']
}

function absolute(path: string) {
  return `${window.location.origin}${path}`
}

async function copyText(value: string) {
  try {
    await navigator.clipboard.writeText(value)
  } catch {
    const area = document.createElement('textarea')
    area.value = value
    area.setAttribute('readonly', 'true')
    document.body.appendChild(area)
    area.select()
    document.execCommand('copy')
    area.remove()
  }
}

export default function TileSharePanel({ regions, bbox, visible }: Props) {
  const [layers, setLayers] = useState<string[]>(() => initialLayers(visible))
  const [keyword, setKeyword] = useState('')
  const [scope, setScope] = useState<Scope>('regions')
  const [days, setDays] = useState<Days>(7)
  const [link, setLink] = useState<TileShareLink | null>(null)
  const [linkKey, setLinkKey] = useState('')
  const [creating, setCreating] = useState(false)
  const [error, setError] = useState('')
  const [copied, setCopied] = useState('')
  const intent = useShareSession((state) => state.intent)
  const regionKey = regions.join(',')
  const layerKey = layers.join(',')
  const bboxKey = bbox.map((value) => value.toFixed(5)).join(',')
  const selectionKey = [regionKey, layerKey, scope, String(days), scope === 'bbox' ? bboxKey : ''].join('|')
  const fresh = link != null && linkKey === selectionKey

  useEffect(() => {
    if (!intent || handledShareIds.has(intent.id)) {
      return
    }
    handledShareIds.add(intent.id)
    void runShareIntent(intent)
  }, [intent])

  async function runShareIntent(nextIntent: ShareIntent) {
    const regionList = nextIntent.regionCodes?.length ? nextIntent.regionCodes : regions
    const nextLayers = nextIntent.layers?.length ? nextIntent.layers : layers
    const nextScope = nextIntent.scope ?? scope
    const nextDays = nextIntent.days ?? days
    if (nextIntent.layers?.length) {
      setLayers(nextIntent.layers)
    }
    if (nextIntent.scope) {
      setScope(nextIntent.scope)
    }
    if (nextIntent.days) {
      setDays(nextIntent.days)
    }
    if (!loadSession()) {
      useAssistantFeed.getState().push('切片服务需要登录。正在打开登录页。')
      window.location.assign('/login')
      return
    }
    if (!nextIntent.run) {
      if (!link) {
        useAssistantFeed.getState().push('还没有切片地址。可以说「生成道路的矢量切片」。')
        return
      }
      const path = nextIntent.copy === 'xyz' ? link.xyzTemplate : link.tilejsonPath
      await copy(path, nextIntent.copy === 'xyz' ? 'XYZ' : 'TileJSON')
      useAssistantFeed.getState().push(nextIntent.copy === 'xyz' ? '已复制 XYZ 模板。' : '已复制 TileJSON。')
      return
    }
    if (regionList.length === 0 || nextLayers.length === 0) {
      useAssistantFeed.getState().push('生成切片前要先有省份和图层。')
      return
    }
    setCreating(true)
    setError('')
    setCopied('')
    try {
      const box = bbox
      const created = await createTileShare({
        regions: regionList.join(','),
        layers: nextLayers,
        scope: nextScope,
        days: nextDays,
        ...(nextScope === 'bbox' ? { minLon: box[0], minLat: box[1], maxLon: box[2], maxLat: box[3] } : {})
      })
      setLink(created)
      setLinkKey([regionList.join(','), nextLayers.join(','), nextScope, String(nextDays), nextScope === 'bbox' ? box.map((value) => value.toFixed(5)).join(',') : ''].join('|'))
      if (nextIntent.copy) {
        const path = nextIntent.copy === 'xyz' ? created.xyzTemplate : created.tilejsonPath
        await copy(path, nextIntent.copy === 'xyz' ? 'XYZ' : 'TileJSON')
        useAssistantFeed.getState().push(nextIntent.copy === 'xyz' ? '已生成切片地址，并复制了 XYZ。' : '已生成切片地址，并复制了 TileJSON。')
      } else {
        useAssistantFeed.getState().push('已生成切片地址，可以复制 TileJSON 或 XYZ。')
      }
    } catch (reason) {
      setLink(null)
      setLinkKey('')
      const text = reason instanceof Error ? reason.message : '生成失败'
      setError(text)
      useAssistantFeed.getState().push(`切片没有生成：${text}`)
    } finally {
      setCreating(false)
    }
  }

  const shown = useMemo(() => {
    const query = keyword.trim().toLowerCase()
    if (!query) {
      return LAYERS
    }
    return LAYERS.filter((layer) => layer.label.toLowerCase().includes(query) || layer.id.includes(query))
  }, [keyword])

  function toggleLayer(id: string) {
    setLayers((current) => {
      const next = new Set(current)
      if (next.has(id)) {
        next.delete(id)
      } else {
        next.add(id)
      }
      return LAYERS.map((layer) => layer.id).filter((item) => next.has(item))
    })
    setError('')
    setCopied('')
  }

  function selectShown() {
    const ids = new Set(shown.map((layer) => layer.id))
    setLayers((current) => LAYERS.map((layer) => layer.id).filter((id) => current.includes(id) || ids.has(id)))
    setError('')
  }

  function clearShown() {
    const ids = new Set(shown.map((layer) => layer.id))
    setLayers((current) => current.filter((id) => !ids.has(id)))
    setError('')
  }

  async function copy(path: string, label: string) {
    await copyText(absolute(path))
    setCopied(label)
  }

  async function generate() {
    if (regions.length === 0 || layers.length === 0) {
      return
    }
    setCreating(true)
    setError('')
    setCopied('')
    try {
      const created = await createTileShare({
        regions: regionKey,
        layers,
        scope,
        days,
        ...(scope === 'bbox' ? { minLon: bbox[0], minLat: bbox[1], maxLon: bbox[2], maxLat: bbox[3] } : {})
      })
      setLink(created)
      setLinkKey(selectionKey)
    } catch (reason) {
      setLink(null)
      setLinkKey('')
      setError(reason instanceof Error ? reason.message : '生成失败')
    } finally {
      setCreating(false)
    }
  }

  const summary = regions.length === 0
    ? '请先在上方选择省份。服务只会包含这些省的数据。'
    : layers.length === 0
      ? '请至少选择一个图层。不会生成空的切片服务。'
      : `已选 ${layers.length} 个图层。${scope === 'bbox' ? '只包含当前视野里与矩形相交的要素。' : '包含已选省份里已发布的要素。'}`

  return (
    <section className="panel">
      <div className="panel-title">
        <span>矢量切片服务</span>
        <Button type="primary" size="small" loading={creating} disabled={regions.length === 0 || layers.length === 0 || creating} onClick={generate}>
          生成服务地址
        </Button>
      </div>
      <p className="hint">
        生成可粘贴到 QGIS、MapLibre 的矢量切片地址。令牌只包含勾选的图层和省份，过期后失效，不能当作登录令牌。切片是 Web Mercator（EPSG:3857），库里的几何仍是 WGS84。建筑和兴趣点从 13 级起才有图形。
      </p>
      <input
        className="share-filter"
        value={keyword}
        placeholder="筛选图层，例如道路、建筑"
        aria-label="筛选图层"
        autoComplete="off"
        onChange={(event) => setKeyword(event.target.value)}
      />
      <div className="quick" role="group" aria-label="图层筛选操作">
        <button type="button" className="chip" onClick={selectShown} disabled={shown.length === 0}>全选</button>
        <button type="button" className="chip" onClick={clearShown} disabled={shown.length === 0}>清空</button>
      </div>
      {shown.length === 0 ? (
        <p className="hint">没有匹配的图层，试试道路、建筑或水系。</p>
      ) : (
        <div className="quick" role="group" aria-label="分享图层">
          {shown.map((layer) => (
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
      )}
      <div className="quick" role="group" aria-label="服务范围">
        <button type="button" className={scope === 'regions' ? 'chip on' : 'chip'} aria-pressed={scope === 'regions'} onClick={() => setScope('regions')}>
          已选省份
        </button>
        <button type="button" className={scope === 'bbox' ? 'chip on' : 'chip'} aria-pressed={scope === 'bbox'} onClick={() => setScope('bbox')}>
          当前视野
        </button>
      </div>
      <div className="quick" role="group" aria-label="有效期">
        {DAY_OPTIONS.map((item) => (
          <button
            key={item.id}
            type="button"
            className={days === item.id ? 'chip on' : 'chip'}
            aria-pressed={days === item.id}
            onClick={() => setDays(item.id)}
          >
            {item.label}
          </button>
        ))}
      </div>
      <p className="hint">{summary}</p>
      {link && !fresh ? <p className="hint">图层或范围已变更，请重新生成地址。</p> : null}
      {fresh && link ? (
        <>
          <div className="share-url">
            <span>TileJSON</span>
            {absolute(link.tilejsonPath)}
          </div>
          <div className="share-url">
            <span>XYZ 模板</span>
            {absolute(link.xyzTemplate)}
          </div>
          <div className="quick">
            <button type="button" className="chip" onClick={() => copy(link.tilejsonPath, 'TileJSON')}>复制 TileJSON</button>
            <button type="button" className="chip" onClick={() => copy(link.xyzTemplate, 'XYZ')}>复制 XYZ</button>
          </div>
          <p className="hint">
            有效期至 {new Date(link.expiresAt).toLocaleString('zh-CN')}。{link.crs}
            {copied ? ` 已复制${copied}。` : ''}
          </p>
          {link.scope === 'regions' && !link.hasFeatures ? (
            <p className="hint">这些省份还没有已发布的要素。地址可以先复制，入库完成后同一链接会开始有图形。</p>
          ) : null}
          <p className="hint export-note">
            QGIS：添加矢量切片图层，类型选 TileJSON，粘贴上面的地址。MapLibre 把 XYZ 模板填进 vector source 的 tiles。
          </p>
        </>
      ) : null}
      {error ? <p className="hint log-error">{error}</p> : null}
    </section>
  )
}
