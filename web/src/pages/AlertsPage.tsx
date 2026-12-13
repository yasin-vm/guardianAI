import { CheckCheck, ShieldAlert } from 'lucide-react'
import type { SafetyAlert } from '../api/client'
import type { LoadState } from './DashboardPage'

interface AlertsPageProps {
  alerts: SafetyAlert[]
  state: LoadState
  error: string | null
  onMarkRead: (alertId: number) => void
}

export function AlertsPage({ alerts, state, error, onMarkRead }: AlertsPageProps) {
  return (
    <div className="page-stack">
      <div className="page-heading">
        <div>
          <span className="eyebrow">Protection updates</span>
          <h1>Safety alerts</h1>
          <p>Device and watchdog notices from your family.</p>
        </div>
        <span className="count-badge">{alerts.filter((alert) => !alert.is_read).length} new</span>
      </div>

      {state === 'loading' && <div className="loading-skeleton" />}
      {state === 'error' && <div className="form-alert error-alert">{error}</div>}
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
                  className="icon-action"
                  title="Mark alert as read"
                  aria-label="Mark alert as read"
                  onClick={() => onMarkRead(alert.id)}
                >
                  <CheckCheck size={18} />
                </button>
              )}
            </article>
          ))}
        </div>
      )}
    </div>
  )
}
