export type UserRole = 'PARENT' | 'CHILD' | 'ADMIN'

export interface UserDto {
  id: number
  family_id: number | null
  role: UserRole
  name: string
  email: string
  created_at: string
}

export interface AuthResponse {
  access_token: string
  refresh_token: string
  token_type: string
  user: UserDto
}

export interface FamilyMember {
  id: number
  name: string
  role: UserRole
  created_at: string
}

export interface FamilyDevice {
  id: number
  child_user_id: number
  device_name: string
  os_type: string
  last_seen_at: string | null
}

export interface FamilyDetails {
  id: number
  family_name: string
  created_at: string
  members: FamilyMember[]
  devices: FamilyDevice[]
}

export interface PairingCode {
  family_id: number
  family_name: string
  pairing_code: string
  expires_at: string
}

export interface UsageEntry {
  id: number
  device_id: number
  app_name: string
  package_name: string
  category: string
  duration_mins: number
  recorded_at: string
}

export interface UsageSummary {
  child_user_id: number
  total_mins: number
  entries: UsageEntry[]
}

export interface LocationDevice {
  device_id: number
  device_name: string
  latest_lat: number | null
  latest_lng: number | null
  battery_level: number | null
  last_seen_at: string | null
}

export interface LiveLocation {
  child_user_id: number
  devices: LocationDevice[]
}

export interface InstalledApp {
  package_name: string
  app_name: string
  category: string
  is_blocked: boolean
  time_limit_mins: number | null
}

export interface PolicyWrite {
  package_name: string
  app_name: string
  time_limit_mins: number | null
  is_blocked: boolean
}

export interface SafetyAlert {
  id: number
  child_user_id: number | null
  alert_type: string
  severity: 'INFO' | 'WARNING' | 'CRITICAL'
  message: string
  is_read: boolean
  created_at: string
}

const apiBaseUrl = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8000')
  .replace(/\/+$/, '')
const SESSION_KEY = 'guardianai.session'
const SESSION_EXPIRED_EVENT = 'guardianai:session-expired'

export class ApiError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.status = status
    this.name = 'ApiError'
  }
}

export function readSession(): AuthResponse | null {
  const raw = localStorage.getItem(SESSION_KEY)
  if (!raw) return null

  try {
    const parsed: unknown = JSON.parse(raw)
    if (
      typeof parsed === 'object' &&
      parsed !== null &&
      'access_token' in parsed &&
      'refresh_token' in parsed &&
      'user' in parsed
    ) {
      return parsed as AuthResponse
    }
  } catch (error) {
    if (!(error instanceof SyntaxError)) throw error
  }

  localStorage.removeItem(SESSION_KEY)
  return null
}

export function storeSession(session: AuthResponse): void {
  localStorage.setItem(SESSION_KEY, JSON.stringify(session))
}

export function clearSession(): void {
  localStorage.removeItem(SESSION_KEY)
}

function notifySessionExpired(): void {
  clearSession()
  window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT))
}

let refreshInFlight: Promise<boolean> | null = null

async function refreshSession(): Promise<boolean> {
  if (refreshInFlight) return refreshInFlight

  const session = readSession()
  if (!session) return false

  refreshInFlight = (async () => {
    let response: Response
    try {
      response = await fetch(`${apiBaseUrl}/auth/refresh`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refresh_token: session.refresh_token }),
      })
    } catch {
      throw new ApiError('Could not reach GuardianAI to refresh your session.', 0)
    }

    if (!response.ok) {
      notifySessionExpired()
      return false
    }

    const refreshed = (await response.json()) as AuthResponse
    storeSession(refreshed)
    return true
  })()

  try {
    return await refreshInFlight
  } finally {
    refreshInFlight = null
  }
}

async function toApiError(response: Response): Promise<ApiError> {
  const text = await response.text()
  if (text) {
    try {
      const body: unknown = JSON.parse(text)
      if (
        typeof body === 'object' &&
        body !== null &&
        'detail' in body &&
        typeof body.detail === 'string'
      ) {
        return new ApiError(body.detail, response.status)
      }
    } catch (error) {
      if (!(error instanceof SyntaxError)) throw error
    }
  }
  return new ApiError(`Request failed with HTTP ${response.status}.`, response.status)
}

async function request<T>(
  path: string,
  init: RequestInit = {},
  authenticated = true,
  retryAfterRefresh = true,
): Promise<T> {
  const send = (): Promise<Response> => {
    const headers = new Headers(init.headers)
    if (init.body && !headers.has('Content-Type')) {
      headers.set('Content-Type', 'application/json')
    }
    if (authenticated) {
      const session = readSession()
      if (session) headers.set('Authorization', `Bearer ${session.access_token}`)
    }
    return fetch(`${apiBaseUrl}${path}`, { ...init, headers })
  }

  let response = await send()
  if (response.status === 401 && authenticated && retryAfterRefresh) {
    const refreshed = await refreshSession()
    if (!refreshed) {
      throw new ApiError('Your session expired. Please sign in again.', 401)
    }
    response = await send()
    if (response.status === 401) {
      notifySessionExpired()
      throw new ApiError('Your session expired. Please sign in again.', 401)
    }
  }
  if (!response.ok) throw await toApiError(response)
  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

const jsonBody = (method: string, value: unknown): RequestInit => ({
  method,
  body: JSON.stringify(value),
})

export const api = {
  login: (email: string, password: string) =>
    request<AuthResponse>(
      '/auth/login',
      jsonBody('POST', { email, password }),
      false,
      false,
    ),

  registerParent: (name: string, email: string, password: string, family_name: string) =>
    request<AuthResponse>(
      '/auth/register',
      jsonBody('POST', { name, email, password, role: 'PARENT', family_name }),
      false,
      false,
    ),

  async logout(): Promise<void> {
    let session = readSession()
    if (!session) return

    const sendLogout = (current: AuthResponse): Promise<Response> =>
      fetch(`${apiBaseUrl}/auth/logout`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${current.access_token}`,
        },
        body: JSON.stringify({ refresh_token: current.refresh_token }),
      })

    let response = await sendLogout(session)
    if (response.status === 401 && await refreshSession()) {
      session = readSession()
      if (session) response = await sendLogout(session)
    }
    if (!response.ok) throw await toApiError(response)
  },

  getFamily: () => request<FamilyDetails>('/family'),

  generatePairingCode: () =>
    request<PairingCode>('/family/pairing-code', { method: 'POST' }),

  getUsage: (childId: number, tzOffsetMins: number) =>
    request<UsageSummary>(
      `/usage/${childId}?tz_offset_mins=${encodeURIComponent(tzOffsetMins)}`,
    ),

  getLiveLocation: (childId: number) =>
    request<LiveLocation>(`/location/${childId}/live`),

  getChildApps: (childId: number) =>
    request<InstalledApp[]>(`/policies/${childId}/apps`),

  savePolicy: (childId: number, policy: PolicyWrite) =>
    request<unknown>(`/policies/${childId}`, jsonBody('PUT', policy)),

  removePolicy: (childId: number, packageName: string) =>
    request<void>(
      `/policies/${childId}/${encodeURIComponent(packageName)}`,
      { method: 'DELETE' },
    ),

  getAlerts: () => request<SafetyAlert[]>('/alerts'),

  markAlertRead: (alertId: number) =>
    request<SafetyAlert>(`/alerts/${alertId}/read`, { method: 'POST' }),
}

export function subscribeToSessionExpiry(handler: () => void): () => void {
  window.addEventListener(SESSION_EXPIRED_EVENT, handler)
  return () => window.removeEventListener(SESSION_EXPIRED_EVENT, handler)
}
