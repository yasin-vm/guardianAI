import { useEffect, useState } from 'react'
import { Battery, Clock3, ExternalLink, MapPin, ShieldAlert } from 'lucide-react'
import type { LiveLocation, UsageSummary } from '../api/client'

export type LoadState = 'idle' | 'loading' | 'ready' | 'paused' | 'error'

interface DashboardPageProps {
  childName: string
  usage: UsageSummary | null
  usageState: LoadState
  usageError: string | null
  location: LiveLocation | null
  locationIsStale: boolean
  locationState: LoadState
  locationError: string | null
}

function formatMinutes(minutes: number): string {
  const hours = Math.floor(minutes / 60)
  const remainder = minutes % 60
  if (hours === 0) return `${remainder} min`
  if (remainder === 0) return `${hours} hr`
  return `${hours} hr ${remainder} min`
}

function formatTimestamp(timestamp: string | null): string {
  if (!timestamp) return 'Not available'
  const date = new Date(timestamp)
  return Number.isNaN(date.getTime())
    ? 'Not available'
    : new Intl.DateTimeFormat(undefined, {
        dateStyle: 'medium',
        timeStyle: 'short',
      }).format(date)
}

function AccessPaused() {
  return (
    <div className="consent-notice">
      <ShieldAlert size={19} />
      <div>
        <strong>Access Paused by Child Consent</strong>
        <span>Your child has paused sharing. No details are shown.</span>
      </div>
    </div>
  )
}

function LoadingCard() {
  return <div className="loading-skeleton" aria-label="Loading data" />
}

function ActiveAppSummary({ usage }: { usage: UsageSummary }) {
  const [now, setNow] = useState(0)
  const nestedApp = typeof usage.active_app === 'object' && usage.active_app !== null
    ? usage.active_app
    : null
  const appName = nestedApp?.app_name ??
    usage.active_app_name ??
    (typeof usage.active_app === 'string' ? usage.active_app : null)
  const activeSince = nestedApp?.started_at ?? usage.active_since ?? null
  const hasActiveApp = nestedApp !== null ||
    (typeof usage.active_app === 'string' && usage.active_app.length > 0) ||
    usage.active_package != null ||
    appName != null

  useEffect(() => {
    const start = window.setTimeout(() => setNow(Date.now()), 0)
    const timer = window.setInterval(() => setNow(Date.now()), 30_000)
    return () => {
      window.clearTimeout(start)
      window.clearInterval(timer)
    }
  }, [])

  if (!hasActiveApp) {
    return (
      <div className="active-app-card">
        <span className="active-app-label">Currently using</span>
        <strong>Home / Screen idle</strong>
      </div>
    )
  }

  const startedAt = new Date(activeSince ?? '')
  const validStartedAt = Number.isFinite(startedAt.getTime())
  const elapsedMins = validStartedAt && now > 0
    ? Math.max(0, Math.floor((now - startedAt.getTime()) / 60_000))
    : validStartedAt ? 0 : null
  const localStartedTime = validStartedAt
    ? new Intl.DateTimeFormat(undefined, { hour: 'numeric', minute: '2-digit' }).format(startedAt)
    : 'Not available'

  return (
    <div className="active-app-card">
      <span className="active-app-label">Currently using</span>
      <strong>{appName || 'App in use'}</strong>
      <span>
        Started {localStartedTime}
        {elapsedMins === null ? '' : ` · ${elapsedMins} min`}
      </span>
    </div>
  )
}

export function DashboardPage({
  childName,
  usage,
  usageState,
  usageError,
  location,
  locationIsStale,
  locationState,
  locationError,
}: DashboardPageProps) {
  const usageEntries = [...(usage?.entries ?? [])]
    .sort((left, right) => right.duration_mins - left.duration_mins)
  const maxDuration = Math.max(1, ...usageEntries.map((entry) => entry.duration_mins))
  const primaryLocation = location?.devices
    .filter((device) => device.last_seen_at !== null)
    .sort(
      (left, right) =>
        new Date(right.last_seen_at!).getTime() - new Date(left.last_seen_at!).getTime(),
    )[0]
  const hasCoordinates = primaryLocation !== undefined &&
    primaryLocation.latest_lat !== null &&
    primaryLocation.latest_lng !== null
  const googleMapsUrl = primaryLocation && hasCoordinates
    ? `https://www.google.com/maps?q=${primaryLocation.latest_lat},${primaryLocation.latest_lng}`
    : null
  return (
    <div className="page-stack">
      <section className="welcome-strip">
        <div>
          <span className="eyebrow">Family wellbeing</span>
          <h1>Good to see you, {childName}.</h1>
          <p>Here&apos;s a gentle snapshot of what your child has chosen to share.</p>
        </div>
        <div className="privacy-chip">
          <span className="privacy-dot" />
          Consent-aware by design
        </div>
      </section>

      <div className="dashboard-grid">
        <section className="panel usage-panel">
          <div className="panel-heading">
            <div className="panel-icon teal-icon"><Clock3 size={19} /></div>
            <div>
              <h2>Screen time</h2>
              <p>Today&apos;s shared app activity</p>
            </div>
          </div>

          {usageState === 'loading' && <LoadingCard />}
          {usageState === 'paused' && <AccessPaused />}
          {usageState === 'error' && <div className="inline-error">{usageError}</div>}
          {usageState === 'ready' && usage && (
            <>
              <div className="usage-total">
                <strong>{formatMinutes(usage.total_mins)}</strong>
                <span>total shared today</span>
              </div>
              <ActiveAppSummary usage={usage} />
              {usageEntries.length === 0 ? (
                <div className="empty-inline">No app activity has been shared today.</div>
              ) : (
                <div className="usage-list">
                  {usageEntries.slice(0, 6).map((entry) => (
                    <div className="usage-row" key={entry.id}>
                      <div className="usage-row-top">
                        <span className="usage-app-name">{entry.app_name}</span>
                        <span>{formatMinutes(entry.duration_mins)}</span>
                      </div>
                      <div className="usage-track">
                        <span
                          className="usage-fill"
                          style={{
                            width: `${Math.max(4, (entry.duration_mins / maxDuration) * 100)}%`,
                          }}
                        />
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </>
          )}
          {usageState === 'idle' && <div className="empty-inline">Select a child to view shared screen time.</div>}
        </section>

        <section className="panel location-panel">
          <div className="panel-heading">
            <div className="panel-icon amber-icon"><MapPin size={19} /></div>
            <div>
              <h2>Live location &amp; battery</h2>
              <p>Only available while location sharing is on</p>
            </div>
          </div>

          {locationState === 'loading' && <LoadingCard />}
          {locationState === 'paused' && <AccessPaused />}
          {locationState === 'error' && <div className="inline-error">{locationError}</div>}
          {locationState === 'ready' && location && (
            primaryLocation ? (
              <div className="location-details">
                {locationIsStale && (
                  <div className="stale-data-notice" role="note">
                    This location and battery reading may be out of date. Open the Child app
                    and tap “Update location now” to refresh it.
                  </div>
                )}
                {hasCoordinates ? (
                  <div className="coordinate-box">
                    <span className="detail-label">Latest coordinates</span>
                    <strong>
                      {primaryLocation.latest_lat?.toFixed(5)}, {primaryLocation.latest_lng?.toFixed(5)}
                    </strong>
                    {googleMapsUrl && (
                      <a
                        className="map-link"
                        href={googleMapsUrl}
                        target="_blank"
                        rel="noreferrer"
                      >
                        Open in Maps <ExternalLink size={15} />
                      </a>
                    )}
                    <span className="detail-muted">{primaryLocation.device_name}</span>
                  </div>
                ) : (
                  <div className="empty-location">
                    <MapPin size={23} />
                    <span>No shared location is available right now.</span>
                  </div>
                )}
                <div className="location-meta">
                  <div className="meta-item">
                    <Battery size={17} />
                    <span>
                      {primaryLocation.battery_level === null
                        ? 'Battery unavailable'
                        : `${primaryLocation.battery_level}% battery${locationIsStale ? ' (stale)' : ''}`}
                    </span>
                  </div>
                  <div className="meta-item">
                    <Clock3 size={17} />
                    <span>Updated {formatTimestamp(primaryLocation.last_seen_at)}</span>
                  </div>
                </div>
              </div>
            ) : (
              <div className="empty-location">
                <MapPin size={23} />
                <span>No shared location is available right now.</span>
              </div>
            )
          )}
          {locationState === 'idle' && <div className="empty-inline">Select a child to view shared location.</div>}
        </section>
      </div>

      <section className="agreement-banner">
        <div className="agreement-mark"><ShieldAlert size={20} /></div>
        <div>
          <strong>Family agreement, built on trust</strong>
          <p>Rules are parent-set. Usage and location sharing can be paused by your child at any time.</p>
        </div>
      </section>
    </div>
  )
}
