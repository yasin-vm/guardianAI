import { useMemo, useState, type FormEvent } from 'react'
import { Check, ChevronRight, PackagePlus, Search, X } from 'lucide-react'
import type { AgeGroup, InstalledApp, Schedule, ScheduleWrite } from '../api/client'
import type { LoadState } from './DashboardPage'
import { RuleControls } from './RuleControls'

type AppFilter = 'All' | 'With rules' | 'Games' | 'Social' | 'Entertainment'
type RuleChoice = 'allowed' | 'limit' | 'blocked'

interface RuleSelection {
  timeLimitMins: number | null
  isBlocked: boolean
}

interface AppRulesPageProps {
  childName: string
  apps: InstalledApp[]
  state: LoadState
  error: string | null
  schedules: Schedule[]
  schedulesState: LoadState
  schedulesError: string | null
  isLocked: boolean | null
  lockState: LoadState
  lockError: string | null
  ageGroup: AgeGroup | null
  onSave: (app: InstalledApp, rule: RuleSelection) => Promise<void>
  onRemove: (packageName: string) => Promise<void>
  onCreateSchedule: (schedule: ScheduleWrite) => Promise<void>
  onToggleSchedule: (scheduleId: number, enabled: boolean) => Promise<void>
  onDeleteSchedule: (scheduleId: number) => Promise<void>
  onSetLocked: (isLocked: boolean) => Promise<void>
  onSetAgeGroup: (ageGroup: AgeGroup) => Promise<void>
}

const filters: AppFilter[] = ['All', 'With rules', 'Games', 'Social', 'Entertainment']

function hasRule(app: InstalledApp): boolean {
  return app.is_blocked || app.time_limit_mins !== null
}

function ruleLabel(app: InstalledApp): string {
  if (app.is_blocked) return 'Blocked'
  if (app.time_limit_mins !== null) return `${app.time_limit_mins} min/day`
  return 'Allowed'
}

function RuleEditor({
  app,
  onClose,
  onSave,
  onRemove,
}: {
  app: InstalledApp
  onClose: () => void
  onSave: (app: InstalledApp, rule: RuleSelection) => Promise<void>
  onRemove: (packageName: string) => Promise<void>
}) {
  const [choice, setChoice] = useState<RuleChoice>(
    app.is_blocked ? 'blocked' : app.time_limit_mins !== null ? 'limit' : 'allowed',
  )
  const [minutes, setMinutes] = useState(app.time_limit_mins?.toString() ?? '')
  const [working, setWorking] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const parsedMinutes = Number(minutes)
  const validMinutes = minutes.trim() !== '' &&
    Number.isInteger(parsedMinutes) &&
    parsedMinutes >= 0

  async function save() {
    setWorking(true)
    setError(null)
    try {
      await onSave(app, {
        timeLimitMins: choice === 'limit' ? parsedMinutes : null,
        isBlocked: choice === 'blocked',
      })
      onClose()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not save this rule.')
    } finally {
      setWorking(false)
    }
  }

  async function remove() {
    setWorking(true)
    setError(null)
    try {
      await onRemove(app.package_name)
      onClose()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not remove this rule.')
    } finally {
      setWorking(false)
    }
  }

  const choices: { id: RuleChoice; title: string; detail: string }[] = [
    { id: 'allowed', title: 'Allowed (no limit)', detail: 'No app restriction is active.' },
    { id: 'limit', title: 'Daily time limit', detail: 'Set a daily allowance for this app.' },
    { id: 'blocked', title: 'Block app completely', detail: 'This app will be blocked on the child device.' },
  ]

  return (
    <div className="modal-backdrop" role="presentation" onMouseDown={(event) => {
      if (event.target === event.currentTarget && !working) onClose()
    }}>
      <section
        className="rule-modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="rule-modal-title"
      >
        <div className="modal-heading">
          <div className="modal-app-icon"><span>{app.app_name.slice(0, 1).toUpperCase()}</span></div>
          <div>
            <span className="eyebrow">Edit app rule</span>
            <h2 id="rule-modal-title">{app.app_name}</h2>
          </div>
          <button type="button" className="icon-action modal-close" onClick={onClose} aria-label="Close editor">
            <X size={19} />
          </button>
        </div>
        <p className="package-line">{app.package_name}</p>

        <div className="choice-list">
          {choices.map((item) => (
            <button
              type="button"
              className={choice === item.id ? 'choice-card selected' : 'choice-card'}
              key={item.id}
              onClick={() => setChoice(item.id)}
              aria-pressed={choice === item.id}
            >
              <span className={choice === item.id ? 'choice-radio checked' : 'choice-radio'}>
                {choice === item.id && <Check size={12} />}
              </span>
              <span className="choice-copy">
                <strong>{item.title}</strong>
                <span>{item.detail}</span>
              </span>
            </button>
          ))}
        </div>

        {choice === 'limit' && (
          <div className="limit-fields">
            <span className="field-caption">Quick limits</span>
            <div className="quick-limit-row">
              {[15, 30, 60, 120].map((value) => (
                <button
                  type="button"
                  className={minutes === String(value) ? 'quick-limit selected' : 'quick-limit'}
                  key={value}
                  onClick={() => setMinutes(String(value))}
                >
                  {value}m
                </button>
              ))}
            </div>
            <label className="field-label">
              Custom minutes per day
              <input
                type="number"
                min={0}
                step={1}
                value={minutes}
                onChange={(event) => setMinutes(event.target.value)}
                placeholder="Enter minutes"
              />
            </label>
            {!validMinutes && <span className="field-error">            Enter a whole number of minutes (0 or more).</span>}
          </div>
        )}

        {error && <div className="form-alert error-alert">{error}</div>}

        <div className="modal-actions">
          <button
            type="button"
            className="text-button danger-text"
            onClick={() => void remove()}
            disabled={working || !hasRule(app)}
          >
            Remove rule
          </button>
          <div className="action-group">
            <button type="button" className="secondary-button" onClick={onClose} disabled={working}>
              Cancel
            </button>
            <button
              type="button"
              className="primary-button"
              onClick={() => void save()}
              disabled={working || (choice === 'limit' && !validMinutes)}
            >
              {working ? 'Saving…' : 'Save rule'}
            </button>
          </div>
        </div>
      </section>
    </div>
  )
}

function ManualAppModal({
  onClose,
  onSelect,
}: {
  onClose: () => void
  onSelect: (app: InstalledApp) => void
}) {
  const [appName, setAppName] = useState('')
  const [packageName, setPackageName] = useState('')

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    onSelect({
      app_name: appName.trim(),
      package_name: packageName.trim(),
      category: 'other',
      is_blocked: false,
      time_limit_mins: null,
    })
  }

  return (
    <div className="modal-backdrop" role="presentation" onMouseDown={(event) => {
      if (event.target === event.currentTarget) onClose()
    }}>
      <section className="rule-modal manual-modal" role="dialog" aria-modal="true" aria-labelledby="manual-title">
        <div className="modal-heading">
          <div className="panel-icon teal-icon"><PackagePlus size={19} /></div>
          <div>
            <span className="eyebrow">Fallback</span>
            <h2 id="manual-title">Add an app manually</h2>
          </div>
          <button type="button" className="icon-action modal-close" onClick={onClose} aria-label="Close">
            <X size={19} />
          </button>
        </div>
        <p className="modal-description">
          Use this only when an installed app is missing from the child&apos;s launchable-app list.
        </p>
        <form className="auth-form" onSubmit={submit}>
          <label className="field-label">
            App name
            <input
              value={appName}
              onChange={(event) => setAppName(event.target.value)}
              required
              maxLength={200}
              placeholder="Example: Study Timer"
            />
          </label>
          <label className="field-label">
            Android package name
            <input
              value={packageName}
              onChange={(event) => setPackageName(event.target.value)}
              required
              maxLength={255}
              placeholder="com.example.studytimer"
            />
          </label>
          <div className="modal-actions">
            <span />
            <div className="action-group">
              <button type="button" className="secondary-button" onClick={onClose}>Cancel</button>
              <button type="submit" className="primary-button">
                Continue <ChevronRight size={16} />
              </button>
            </div>
          </div>
        </form>
      </section>
    </div>
  )
}

export function AppRulesPage({
  childName,
  apps,
  state,
  error,
  schedules,
  schedulesState,
  schedulesError,
  isLocked,
  lockState,
  lockError,
  ageGroup,
  onSave,
  onRemove,
  onCreateSchedule,
  onToggleSchedule,
  onDeleteSchedule,
  onSetLocked,
  onSetAgeGroup,
}: AppRulesPageProps) {
  const [search, setSearch] = useState('')
  const [filter, setFilter] = useState<AppFilter>('All')
  const [selectedApp, setSelectedApp] = useState<InstalledApp | null>(null)
  const [showManual, setShowManual] = useState(false)
  const filteredApps = useMemo(() => apps.filter((app) => {
    const matchesSearch = !search.trim() ||
      app.app_name.toLocaleLowerCase().includes(search.trim().toLocaleLowerCase()) ||
      app.category.toLocaleLowerCase().includes(search.trim().toLocaleLowerCase())
    const matchesFilter = filter === 'All' ||
      (filter === 'With rules' && hasRule(app)) ||
      (filter === 'Games' && app.category === 'game') ||
      (filter === 'Social' && app.category === 'social') ||
      (filter === 'Entertainment' && app.category === 'entertainment')
    return matchesSearch && matchesFilter
  }), [apps, filter, search])

  return (
    <div className="page-stack">
      <div className="page-heading rules-heading">
        <div>
          <span className="eyebrow">Parent-set boundaries</span>
          <h1>App rules</h1>
          <p>Choose an app to set or change its daily limits for {childName}.</p>
        </div>
        <button type="button" className="secondary-button manual-trigger" onClick={() => setShowManual(true)}>
          <PackagePlus size={16} /> Add manually
        </button>
      </div>

      <RuleControls
        apps={apps}
        schedules={schedules}
        schedulesState={schedulesState}
        schedulesError={schedulesError}
        isLocked={isLocked}
        lockState={lockState}
        lockError={lockError}
        ageGroup={ageGroup}
        onCreateSchedule={onCreateSchedule}
        onToggleSchedule={onToggleSchedule}
        onDeleteSchedule={onDeleteSchedule}
        onSetLocked={onSetLocked}
        onSetAgeGroup={onSetAgeGroup}
      />

      <div className="rules-toolbar">
        <label className="search-field">
          <Search size={18} />
          <input
            value={search}
            onChange={(event) => setSearch(event.target.value)}
            placeholder="Search app name or category"
            aria-label="Search installed apps"
          />
          {search && (
            <button type="button" onClick={() => setSearch('')} aria-label="Clear search">
              <X size={16} />
            </button>
          )}
        </label>
        <div className="filter-row" role="group" aria-label="Filter apps">
          {filters.map((item) => (
            <button
              type="button"
              className={filter === item ? 'filter-pill active' : 'filter-pill'}
              key={item}
              onClick={() => setFilter(item)}
              aria-pressed={filter === item}
            >
              {item}
            </button>
          ))}
        </div>
      </div>

      {state === 'loading' && <div className="loading-skeleton tall-skeleton" />}
      {state === 'error' && <div className="form-alert error-alert">{error}</div>}
      {state === 'paused' && (
        <div className="form-alert">
          Installed apps and rules are available independently of usage-sharing consent.
        </div>
      )}
      {state === 'ready' && apps.length === 0 && (
        <section className="panel empty-panel">
          <div className="empty-icon"><PackagePlus size={24} /></div>
          <h2>No installed apps synced yet</h2>
          <p>When the child&apos;s Android app connects, its launchable apps will appear here.</p>
          <button type="button" className="secondary-button" onClick={() => setShowManual(true)}>
            <PackagePlus size={16} /> Add an app manually
          </button>
        </section>
      )}
      {state === 'ready' && apps.length > 0 && (
        <section className="panel app-table-panel">
          <div className="table-caption">
            <span>{filteredApps.length} of {apps.length} installed apps</span>
            <span>Rules apply on the child&apos;s device</span>
          </div>
          {filteredApps.length === 0 ? (
            <div className="empty-inline table-empty">No apps match this search or filter.</div>
          ) : (
            <div className="app-table-scroll">
              <table className="app-table">
                <thead>
                  <tr>
                    <th>App</th>
                    <th>Category</th>
                    <th>Package name</th>
                    <th>Current rule</th>
                    <th><span className="sr-only">Edit</span></th>
                  </tr>
                </thead>
                <tbody>
                  {filteredApps.map((app) => (
                    <tr
                      key={app.package_name}
                      className="app-table-row"
                      tabIndex={0}
                      aria-label={`Edit ${app.app_name} rule`}
                      onClick={() => setSelectedApp(app)}
                      onKeyDown={(event) => {
                        if (event.key === 'Enter' || event.key === ' ') {
                          event.preventDefault()
                          setSelectedApp(app)
                        }
                      }}
                    >
                      <td>
                        <div className="app-name-cell">
                          <span className="app-avatar">{app.app_name.slice(0, 1).toUpperCase()}</span>
                          <strong>{app.app_name}</strong>
                        </div>
                      </td>
                      <td><span className="category-badge">{app.category}</span></td>
                      <td><code className="package-name">{app.package_name}</code></td>
                      <td>
                        <span className={app.is_blocked ? 'rule-badge blocked' : hasRule(app) ? 'rule-badge limited' : 'rule-badge allowed'}>
                          <span className="badge-dot" />
                          {ruleLabel(app)}
                        </span>
                      </td>
                      <td><ChevronRight size={17} className="row-chevron" /></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {selectedApp && (
        <RuleEditor
          key={selectedApp.package_name}
          app={selectedApp}
          onClose={() => setSelectedApp(null)}
          onSave={onSave}
          onRemove={onRemove}
        />
      )}
      {showManual && (
        <ManualAppModal
          onClose={() => setShowManual(false)}
          onSelect={(app) => {
            setShowManual(false)
            setSelectedApp(app)
          }}
        />
      )}
    </div>
  )
}
