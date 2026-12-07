const SESSION_KEY = 'aomap.session'

export interface Session {
  token: string
  userId: number
  orgId: number
  role: string
  name: string
  email: string
}

export function loadSession(): Session | null {
  try {
    const saved = JSON.parse(localStorage.getItem(SESSION_KEY) || '')
    if (saved && typeof saved.token === 'string' && saved.token) {
      return saved as Session
    }
  } catch {
    // 没有登录记录时留在登录页。
  }
  return null
}

export function saveSession(session: Session) {
  localStorage.setItem(SESSION_KEY, JSON.stringify(session))
}

export function clearSession() {
  localStorage.removeItem(SESSION_KEY)
}

export function authHeader(): Record<string, string> {
  const session = loadSession()
  return session ? { Authorization: `Bearer ${session.token}` } : {}
}

export async function api<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...authHeader(),
      ...(init?.headers ?? {})
    }
  })
  const body = await response.json().catch(() => null)
  if (response.status === 401) {
    clearSession()
    if (!window.location.pathname.startsWith('/login')) {
      window.location.assign('/login')
    }
  }
  if (!response.ok || !body || body.code !== 0) {
    throw new Error(body?.message || `请求失败（${response.status}）`)
  }
  return body.data as T
}

export interface TileShareRequest {
  regions: string
  layers: string[]
  scope: 'regions' | 'bbox'
  days: number
  minLon?: number
  minLat?: number
  maxLon?: number
  maxLat?: number
}

export interface TileShareLink {
  token: string
  expiresAt: string
  tilejsonPath: string
  xyzTemplate: string
  layers: string[]
  layerDetails: { id: string; label: string; minzoom: number; maxzoom: number }[]
  regions: string[]
  scope: string
  bounds: number[]
  minzoom: number
  maxzoom: number
  crs: string
  hasFeatures: boolean
}

export function createTileShare(body: TileShareRequest) {
  return api<TileShareLink>('/api/v1/geo/tiles/shares', {
    method: 'POST',
    body: JSON.stringify(body)
  })
}

export interface ExportRequestBody {
  regions: string
  layers: string[]
  format: 'geojson' | 'shp' | 'kml'
  scope: 'regions' | 'bbox' | 'admins'
  admins?: string[]
  minLon?: number
  minLat?: number
  maxLon?: number
  maxLat?: number
}

export async function downloadExport(body: ExportRequestBody): Promise<string> {
  const response = await fetch('/api/v1/geo/export', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...authHeader()
    },
    body: JSON.stringify(body)
  })
  if (response.status === 401) {
    clearSession()
    if (!window.location.pathname.startsWith('/login')) {
      window.location.assign('/login')
    }
    throw new Error('请先登录')
  }
  if (!response.ok) {
    const payload = await response.json().catch(() => null)
    throw new Error(payload?.message || `导出失败（${response.status}）`)
  }
  const blob = await response.blob()
  const disposition = response.headers.get('Content-Disposition') || ''
  const matched = /filename="([^"]+)"/.exec(disposition)
  const filename = matched?.[1] || 'aomap-export'
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
  return filename
}
