import { useEffect, useMemo, useRef, useState } from 'react'
import {
  Bell,
  ChevronDown,
  Clock3,
  Home,
  LoaderCircle,
  LogOut,
  RefreshCw,
  ShieldCheck,
  Users,
} from 'lucide-react'
import { api, ApiError } from '../api/client'
import type {
  FamilyDetails,
  InstalledApp,
  LiveLocation,
  PairingCode,
  SafetyAlert,
  UsageSummary,
} from '../api/client'
import { useAuth } from '../auth/AuthContext'
import { AlertsPage } from '../pages/AlertsPage'
import { AppRulesPage } from '../pages/AppRulesPage'
import { DashboardPage, type LoadState } from '../pages/DashboardPage'
import { FamilyPage } from '../pages/FamilyPage'

type PortalTab = 'dashboard' | 'apps' | 'family' | 'alerts'

interface PortalLink {
  id: PortalTab
  label: string
  icon: typeof Home
}

const portalLinks: PortalLink[] = [
  { id: 'dashboard', label: 'Dashboard', icon: Home },
  { id: 'apps', label: 'App rules', icon: Clock3 },
  { id: 'family', label: 'Family & pairing', icon: Users },
  { id: 'alerts', label: 'Safety alerts', icon: Bell },
]

function messageFrom(error: unknown): string {
  return error instanceof Error ? error.message : 'Something went wrong. Please try again.'
}

function loadStateFrom(error: unknown): LoadState {
  return error instanceof ApiError && error.status === 403 ? 'paused' : 'error'
}

function locationReportIsStale(location: LiveLocation): boolean {
  const latestSeen = location.devices
    .map((device) => device.last_seen_at)
    .filter((timestamp): timestamp is string => timestamp !== null)
    .filter((timestamp) => Number.isFinite(Date.parse(timestamp)))
    .sort((left, right) => Date.parse(right) - Date.parse(left))[0]
  const timestamp = latestSeen ? Date.parse(latestSeen) : Number.NaN
  return !Number.isFinite(timestamp) ||
    Date.now() - timestamp > LOCATION_STALE_AFTER_MILLIS
}

const LOCATION_STALE_AFTER_MILLIS = 15 * 60 * 1000

function NoChildCard({ onPair }: { onPair: () => void }) {
  return (
    <section className="panel empty-panel">
      <div className="empty-icon"><Users size={24} /></div>
      <h2>Connect your child&apos;s device</h2>
      <p>Generate a one-time pairing code to bring your child into this family space.</p>
      <button type="button" className="primary-button" onClick={onPair}>
        Generate pairing code
      </button>
    </section>
  )
}

export function ParentPortal() {
  const { session, signOut: signOutFromAuth } = useAuth()
  const [activeTab, setActiveTab] = useState<PortalTab>('dashboard')
  const [family, setFamily] = useState<FamilyDetails | null>(null)
  const [familyState, setFamilyState] = useState<LoadState>('loading')
  const [familyError, setFamilyError] = useState<string | null>(null)
  const [selectedChildId, setSelectedChildId] = useState<number | null>(null)
  const [usage, setUsage] = useState<UsageSummary | null>(null)
  const [usageState, setUsageState] = useState<LoadState>('idle')
  const [usageError, setUsageError] = useState<string | null>(null)
  const [location, setLocation] = useState<LiveLocation | null>(null)
  const [locationIsStale, setLocationIsStale] = useState(false)
  const [locationState, setLocationState] = useState<LoadState>('idle')
  const [locationError, setLocationError] = useState<string | null>(null)
  const [apps, setApps] = useState<InstalledApp[]>([])
  const [appsState, setAppsState] = useState<LoadState>('idle')
  const [appsError, setAppsError] = useState<string | null>(null)
  const [alerts, setAlerts] = useState<SafetyAlert[]>([])
  const [alertsState, setAlertsState] = useState<LoadState>('loading')
  const [alertsError, setAlertsError] = useState<string | null>(null)
  const [pairingCode, setPairingCode] = useState<PairingCode | null>(null)
  const [pairing, setPairing] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const [refreshVersion, setRefreshVersion] = useState(0)
  const [familyVersion, setFamilyVersion] = useState(0)
  const [alertsVersion, setAlertsVersion] = useState(0)
  const selectedChildRef = useRef<number | null>(null)

  const children = useMemo(
    () => family?.members.filter((member) => member.role === 'CHILD') ?? [],
    [family],
  )
  const selectedChild = children.find((child) => child.id === selectedChildId) ?? null
  const unreadAlerts = alerts.filter((alert) => !alert.is_read).length
  const showProtectionRestoredBanner = alerts.some((alert) =>
    !alert.is_read &&
    (alert.alert_type === 'ACCESSIBILITY_RESTORED' ||
      alert.alert_type === 'USAGE_ACCESS_RESTORED'),
  )
  const isRefreshing = familyState === 'loading' ||
    alertsState === 'loading' ||
    (activeTab === 'dashboard' && (usageState === 'loading' || locationState === 'loading')) ||
    (activeTab === 'apps' && appsState === 'loading')

  function resetChildData(childId: number | null) {
    setUsage(null)
    setLocation(null)
    setLocationIsStale(false)
    setApps([])
    setUsageError(null)
    setLocationError(null)
    setAppsError(null)
    setUsageState(childId !== null && activeTab === 'dashboard' ? 'loading' : 'idle')
    setLocationState(childId !== null && activeTab === 'dashboard' ? 'loading' : 'idle')
    setAppsState(childId !== null && activeTab === 'apps' ? 'loading' : 'idle')
  }

  function selectChild(childId: number | null) {
    selectedChildRef.current = childId
    resetChildData(childId)
    setSelectedChildId(childId)
  }

  function selectTab(tab: PortalTab) {
    setActiveTab(tab)
    if (selectedChildId === null) return
    if (tab === 'dashboard') {
      setUsageState('loading')
      setLocationState('loading')
      setUsageError(null)
      setLocationError(null)
    } else if (tab === 'apps') {
      setAppsState('loading')
      setAppsError(null)
    }
  }

  useEffect(() => {
    let active = true
    api.getFamily().then((result) => {
      if (!active) return
      setFamily(result)
      setFamilyState('ready')
      const currentChildId = selectedChildRef.current
      const nextChildId = result.members.some(
        (member) => member.id === currentChildId && member.role === 'CHILD',
      )
        ? currentChildId
        : result.members.find((member) => member.role === 'CHILD')?.id ?? null
      selectedChildRef.current = nextChildId
      setSelectedChildId(nextChildId)
      setUsage(null)
      setLocation(null)
      setLocationIsStale(false)
      setApps([])
      setUsageError(null)
      setLocationError(null)
      setAppsError(null)
      setUsageState(nextChildId === null ? 'idle' : 'loading')
      setLocationState(nextChildId === null ? 'idle' : 'loading')
      setAppsState(nextChildId === null ? 'idle' : 'loading')
    }).catch((error: unknown) => {
      if (!active) return
      setFamily(null)
      selectedChildRef.current = null
      setSelectedChildId(null)
      setUsage(null)
      setLocation(null)
      setLocationIsStale(false)
      setApps([])
      setUsageState('idle')
      setLocationState('idle')
      setAppsState('idle')
      setFamilyError(messageFrom(error))
      setFamilyState(loadStateFrom(error))
    })
    return () => { active = false }
  }, [session?.user.id, familyVersion])

  useEffect(() => {
    if (selectedChildId === null) return

    let active = true

    if (activeTab === 'dashboard') {
      api.getUsage(selectedChildId, -new Date().getTimezoneOffset()).then((result) => {
        if (!active) return
        setUsage(result)
        setUsageState('ready')
      }).catch((error: unknown) => {
        if (!active) return
        setUsage(null)
        setUsageError(messageFrom(error))
        setUsageState(loadStateFrom(error))
      })

      api.getLiveLocation(selectedChildId).then((result) => {
        if (!active) return
        setLocation(result)
        setLocationIsStale(locationReportIsStale(result))
        setLocationState('ready')
      }).catch((error: unknown) => {
        if (!active) return
        setLocation(null)
        setLocationIsStale(false)
        setLocationError(messageFrom(error))
        setLocationState(loadStateFrom(error))
      })
    } else if (activeTab === 'apps') {
      api.getChildApps(selectedChildId).then((result) => {
        if (!active) return
        setApps(result)
        setAppsState('ready')
      }).catch((error: unknown) => {
        if (!active) return
        setApps([])
        setAppsError(messageFrom(error))
        setAppsState(loadStateFrom(error))
      })
    }

    return () => { active = false }
  }, [activeTab, selectedChildId, refreshVersion])

  useEffect(() => {
    let active = true
    api.getAlerts().then((result) => {
      if (!active) return
      setAlerts(result)
      setAlertsState('ready')
    }).catch((error: unknown) => {
      if (!active) return
      setAlertsError(messageFrom(error))
      setAlertsState(loadStateFrom(error))
    })
    return () => { active = false }
  }, [alertsVersion, session?.user.id])

  function refreshAll() {
    setActionError(null)
    setFamilyError(null)
    setFamilyState('loading')
    setAlerts([])
    setAlertsState('loading')
    setAlertsError(null)
    resetChildData(selectedChildRef.current)
    setRefreshVersion((version) => version + 1)
    setFamilyVersion((version) => version + 1)
    setAlertsVersion((version) => version + 1)
  }

  async function generatePairingCode() {
    setPairing(true)
    setActionError(null)
    try {
      const code = await api.generatePairingCode()
      setPairingCode(code)
      setActiveTab('family')
    } catch (error) {
      setActionError(messageFrom(error))
    } finally {
      setPairing(false)
    }
  }

  async function reloadApps(childId: number) {
    const updated = await api.getChildApps(childId)
    if (selectedChildRef.current !== childId) return
    setApps(updated)
    setAppsState('ready')
    setAppsError(null)
  }

  async function savePolicy(app: InstalledApp, rule: { timeLimitMins: number | null; isBlocked: boolean }) {
    if (selectedChildId === null) throw new Error('Select a child before saving an app rule.')
    setActionError(null)
    try {
      await api.savePolicy(selectedChildId, {
        package_name: app.package_name,
        app_name: app.app_name,
        time_limit_mins: rule.timeLimitMins,
        is_blocked: rule.isBlocked,
      })
      await reloadApps(selectedChildId)
    } catch (error) {
      setActionError(messageFrom(error))
      throw error
    }
  }

  async function removePolicy(packageName: string) {
    if (selectedChildId === null) throw new Error('Select a child before removing an app rule.')
    setActionError(null)
    try {
      await api.removePolicy(selectedChildId, packageName)
      await reloadApps(selectedChildId)
    } catch (error) {
      setActionError(messageFrom(error))
      throw error
    }
  }

  async function markAlertRead(alertId: number) {
    setActionError(null)
    try {
      const updated = await api.markAlertRead(alertId)
      setAlerts((current) => current.map((alert) => alert.id === updated.id ? updated : alert))
    } catch (error) {
      setActionError(messageFrom(error))
    }
  }

  async function markAllAlertsRead() {
    const unread = alerts.filter((alert) => !alert.is_read)
    if (unread.length === 0) return

    setActionError(null)
    const results = await Promise.allSettled(
      unread.map((alert) => api.markAlertRead(alert.id)),
    )
    const updatedAlerts = results.flatMap((result) =>
      result.status === 'fulfilled' ? [result.value] : [],
    )
    const failureCount = results.length - updatedAlerts.length
    if (updatedAlerts.length > 0) {
      const byId = new Map(updatedAlerts.map((alert) => [alert.id, alert]))
      setAlerts((current) => current.map((alert) => byId.get(alert.id) ?? alert))
    }
    if (failureCount > 0) {
      setActionError(
        `Marked ${updatedAlerts.length} alert(s) read; ${failureCount} could not be updated.`,
      )
    }
  }

  const signOut = () => {
    void signOutAction()
  }

  async function signOutAction() {
    try {
      await signOutFromAuth()
    } catch {
      // AuthProvider keeps the local sign-out and reports server revocation status.
    }
  }

  const pageTitle = portalLinks.find((link) => link.id === activeTab)?.label ?? 'Dashboard'

  return (
    <div className="portal-shell">
      <header className="topbar">
        <a className="brand-lockup portal-brand" href="/" aria-label="GuardianAI home">
          <div className="brand-mark"><ShieldCheck size={22} strokeWidth={2.2} /></div>
          <span>Guardian<span className="brand-accent">AI</span></span>
        </a>
        <div className="topbar-context">
          <label className="child-select-label" htmlFor="child-select">Child</label>
          <div className="child-select-wrap">
            <select
              id="child-select"
              value={selectedChildId ?? ''}
              onChange={(event) => selectChild(event.target.value ? Number(event.target.value) : null)}
              disabled={children.length === 0}
            >
              {children.length === 0 && <option value="">No child paired</option>}
              {children.map((child) => <option value={child.id} key={child.id}>{child.name}</option>)}
            </select>
            <ChevronDown size={16} aria-hidden="true" />
          </div>
        </div>
        <div className="topbar-actions">
          <button type="button" className="secondary-button refresh-button" onClick={refreshAll} disabled={isRefreshing}>
            {isRefreshing ? <LoaderCircle className="spin" size={16} /> : <RefreshCw size={16} />}
            <span>Refresh</span>
          </button>
          <button type="button" className="signout-button" onClick={signOut}>
            <LogOut size={17} /><span>Sign out</span>
          </button>
        </div>
      </header>

      <div className="portal-body">
        <aside className="sidebar">
          <div className="sidebar-label">FAMILY SPACE</div>
          <nav className="sidebar-nav" aria-label="Main navigation">
            {portalLinks.map(({ id, label, icon: Icon }) => (
              <button
                type="button"
                className={activeTab === id ? 'nav-item active' : 'nav-item'}
                key={id}
                onClick={() => { selectTab(id); setActionError(null) }}
              >
                <Icon size={18} />
                <span>{label}</span>
                {id === 'alerts' && unreadAlerts > 0 && <span className="nav-count">{unreadAlerts}</span>}
              </button>
            ))}
          </nav>
          <div className="sidebar-bottom">
            <div className="sidebar-privacy-icon"><ShieldCheck size={18} /></div>
            <strong>Privacy first</strong>
            <p>Your child controls what personal data is shared.</p>
          </div>
        </aside>

        <main className="portal-main">
          <div className="mobile-page-title">
            <span className="eyebrow">{family?.family_name ?? 'GuardianAI family'}</span>
            <h1>{pageTitle}</h1>
          </div>
          {actionError && (
            <div className="form-alert error-alert portal-action-error" role="alert">
              {actionError}
            </div>
          )}
          {familyState === 'loading' && !family ? (
            <div className="loading-skeleton tall-skeleton" />
          ) : familyState === 'error' && !family ? (
            <section className="panel empty-panel">
              <h2>Family space unavailable</h2>
              <p>{familyError}</p>
              <button type="button" className="secondary-button" onClick={refreshAll}>Try again</button>
            </section>
          ) : (
            <>
              {activeTab === 'dashboard' && (selectedChild ? (
                <DashboardPage
                  childName={selectedChild.name}
                  usage={usage}
                  usageState={usageState}
                  usageError={usageError}
                  location={location}
                  locationIsStale={locationIsStale}
                  locationState={locationState}
                  locationError={locationError}
                />
              ) : <NoChildCard onPair={() => { setActiveTab('family'); void generatePairingCode() }} />)}

              {activeTab === 'apps' && (selectedChild ? (
                <AppRulesPage
                  childName={selectedChild.name}
                  apps={apps}
                  state={appsState}
                  error={appsError}
                  onSave={savePolicy}
                  onRemove={removePolicy}
                />
              ) : <NoChildCard onPair={() => { setActiveTab('family'); void generatePairingCode() }} />)}

              {activeTab === 'family' && (
                <FamilyPage
                  family={family}
                  familyError={familyError}
                  pairingCode={pairingCode}
                  isGenerating={pairing}
                  onGenerateCode={() => void generatePairingCode()}
                />
              )}

              {activeTab === 'alerts' && (
                <AlertsPage
                  alerts={alerts}
                  state={alertsState}
                  error={alertsError}
                  onMarkRead={(id) => void markAlertRead(id)}
                  onMarkAllRead={() => void markAllAlertsRead()}
                  showProtectionRestoredBanner={showProtectionRestoredBanner}
                />
              )}
            </>
          )}
        </main>
      </div>
    </div>
  )
}
