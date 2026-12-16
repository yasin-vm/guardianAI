import { CheckCheck, ShieldAlert } from 'lucide-react'
import type { SafetyAlert } from '../api/client'
import type { LoadState } from './DashboardPage'

interface AlertsPageProps {
  alerts: SafetyAlert[]
  state: LoadState
  error: string | null
  onMarkRead: (alertId: number) => void
  onMarkAllRead: () => void
  showProtectionRestoredBanner: boolean
}

export function AlertsPage({
  alerts,
  state,
  error,
  onMarkRead,
  onMarkAllRead,
  showProtectionRestoredBanner,
}: AlertsPageProps) {
  const unreadCount = alerts.filter((alert) => !alert.is_read).length

  return (
    <div className="page-stack">
      <div className="page-heading">
        <div>
          <span className="eyebrow">Protection updates</span>
          <h1>Safety alerts</h1>
          <p>Device and watchdog notices from your family.</p>
        </div>
        <div className="alert-heading-actions">
          <span className="count-badge">{unreadCount} new</span>
          {unreadCount > 0 && (
            <button type="button" className="secondary-button" onClick={onMarkAllRead}>
              Mark all read
            </button>
          )}
        </div>
      </div>

      {state === 'loading' && <div className="loading-skeleton" />}
      {state === 'error' && <div className="form-alert error-alert">{error}</div>}
      {state === 'ready' && showProtectionRestoredBanner && (
        <div className="restored-alert-banner" role="status">
          <CheckCheck size={18} />
          <span>A device protection permission has been restored.</span>
        </div>
      )}
      {state === 'ready' && alerts.length === 0 && (
        <section className="panel empty-panel">
          <div className="empty-icon"><ShieldAlert size={25} /></div>
          <h2>You&apos;re all caught up</h2>
          <p>Safety and device alerts will appear here.</p>
        </section>
      )}
      {state === 'ready' && alerts.length > 0 && (
        <div className="alert-list">
          {alerts.map((alert) => (
            <article className={alert.is_read ? 'panel alert-card read' : 'panel alert-card'} key={alert.id}>
              <div className="alert-icon"><ShieldAlert size={19} /></div>
              <div className="alert-copy">
                <div className="alert-title-row">
                  <h2>{alert.alert_type.replaceAll('_', ' ')}</h2>
                  <span className={`severity-pill severity-${alert.severity.toLowerCase()}`}>
                    {alert.severity}
                  </span>
                </div>
                <p>{alert.message}</p>
                <time dateTime={alert.created_at}>
                  {new Intl.DateTimeFormat(undefined, {
                    dateStyle: 'medium',
                    timeStyle: 'short',
                  }).format(new Date(alert.created_at))}
                </time>
              </div>
              {!alert.is_read && (
                <button
                  type="button"
                  className="secondary-button mark-read-button"
                  onClick={() => onMarkRead(alert.id)}
                >
                  <CheckCheck size={18} />
                  <span>Mark read</span>
                </button>
              )}
            </article>
          ))}
        </div>
      )}
    </div>
  )
}
