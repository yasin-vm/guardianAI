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

export interface AdminSummaryDto {
  total_users: number
  parents_count: number
  children_count: number
  admins_count: number
  families_count: number
  ai_calls_today: number
  ai_service_enabled: boolean
}

export interface AdminLogDto {
  id: number
  action: string
  resource: string
  result: string
  created_at: string
}

export const api = {
  login: (email: string, password: string) =>
    request<AuthResponse>(
      '/auth/login',
      jsonBody('POST', { email, password }),
      false,
      false,
    ),

  getAdminSummary: () => request<AdminSummaryDto>('/admin/summary'),

  getAdminLogs: (limit = 50) =>
    request<AdminLogDto[]>(`/admin/logs?limit=${encodeURIComponent(String(limit))}`),

  setAdminAiService: (enabled: boolean) =>
    request<{ ai_service_enabled: boolean }>(
      '/admin/ai-service',
      jsonBody('PUT', { enabled }),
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
}

export function subscribeToSessionExpiry(handler: () => void): () => void {
  window.addEventListener(SESSION_EXPIRED_EVENT, handler)
  return () => window.removeEventListener(SESSION_EXPIRED_EVENT, handler)
}
