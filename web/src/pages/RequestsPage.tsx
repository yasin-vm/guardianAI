import { useState } from 'react'
import { Check, Clock3, X } from 'lucide-react'
import type { ChildRequest } from '../api/client'
import type { LoadState } from './DashboardPage'

interface RequestsPageProps {
  childName: string
  requests: ChildRequest[]
  state: LoadState
  error: string | null
  onResolve: (request: ChildRequest, resolution: 15 | 30 | 'DENIED') => Promise<void>
}

function requestTime(timestamp: string): string {
  const date = new Date(timestamp)
  return Number.isNaN(date.getTime())
    ? 'Time unavailable'
    : new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(date)
}

export function RequestsPage({ childName, requests, state, error, onResolve }: RequestsPageProps) {
  const pending = requests.filter((request) => request.status === 'PENDING')

  return (
    <div className="page-stack">
      <div className="page-heading">
        <div>
          <span className="eyebrow">Family agreement</span>
          <h1>Time requests</h1>
          <p>Review {childName}&apos;s requests for a little more time.</p>
        </div>
        <span className="count-badge">{pending.length} pending</span>
      </div>

      {state === 'loading' && <div className="loading-skeleton tall-skeleton" />}
      {state === 'error' && <div className="form-alert error-alert" role="alert">{error}</div>}
      {state === 'paused' && (
        <div className="form-alert error-alert" role="alert">{error ?? 'Requests are currently unavailable.'}</div>
      )}
      {state === 'ready' && pending.length === 0 && (
        <section className="panel empty-panel">
          <div className="empty-icon"><Check size={24} /></div>
          <h2>No pending time requests</h2>
          <p>New requests from your child will appear here for you to review.</p>
        </section>
      )}
      {state === 'ready' && pending.length > 0 && (
        <div className="request-list">
          {pending.map((request) => (
            <RequestCard key={request.id} request={request} onResolve={onResolve} />
          ))}
        </div>
      )}
    </div>
  )
}

function RequestCard({
  request,
  onResolve,
}: {
  request: ChildRequest
  onResolve: RequestsPageProps['onResolve']
}) {
  const [working, setWorking] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function resolve(resolution: 15 | 30 | 'DENIED') {
    setWorking(true)
    setError(null)
    try {
      await onResolve(request, resolution)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not resolve this request.')
    } finally {
      setWorking(false)
    }
  }

  return (
    <article className="panel request-card">
      <div className="request-icon"><Clock3 size={19} /></div>
      <div className="request-copy">
        <div className="request-title-row">
          <h2>More time for {request.app_name}</h2>
          <span className="request-minutes">{request.requested_mins} min requested</span>
        </div>
        {request.reason && <p className="request-reason">“{request.reason}”</p>}
        <time dateTime={request.created_at}>{requestTime(request.created_at)}</time>
        {error && <div className="form-alert error-alert" role="alert">{error}</div>}
        <div className="request-actions">
          <button type="button" className="primary-button" disabled={working} onClick={() => void resolve(15)}>
            <Check size={15} /> Approve 15 min
          </button>
          <button type="button" className="secondary-button" disabled={working} onClick={() => void resolve(30)}>
            <Check size={15} /> Approve 30 min
          </button>
          <button type="button" className="text-button danger-text" disabled={working} onClick={() => void resolve('DENIED')}>
            <X size={15} /> Deny
          </button>
        </div>
      </div>
    </article>
  )
}
