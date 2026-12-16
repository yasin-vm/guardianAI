import { useState, type FormEvent } from 'react'
import { Clock3, LockKeyhole, Plus, ShieldCheck, Trash2 } from 'lucide-react'
import type {
  AgeGroup,
  InstalledApp,
  Schedule,
  ScheduleType,
  ScheduleWrite,
} from '../api/client'
import type { LoadState } from './DashboardPage'

const weekdays = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun']

interface RuleControlsProps {
  apps: InstalledApp[]
  schedules: Schedule[]
  schedulesState: LoadState
  schedulesError: string | null
  isLocked: boolean | null
  lockState: LoadState
  lockError: string | null
  ageGroup: AgeGroup | null
  onCreateSchedule: (schedule: ScheduleWrite) => Promise<void>
  onToggleSchedule: (scheduleId: number, enabled: boolean) => Promise<void>
  onDeleteSchedule: (scheduleId: number) => Promise<void>
  onSetLocked: (isLocked: boolean) => Promise<void>
  onSetAgeGroup: (ageGroup: AgeGroup) => Promise<void>
}

function ScheduleCreator({
  apps,
  onCreate,
}: {
  apps: InstalledApp[]
  onCreate: (schedule: ScheduleWrite) => Promise<void>
}) {
  const [type, setType] = useState<ScheduleType>('BEDTIME')
  const [startTime, setStartTime] = useState('21:00')
  const [endTime, setEndTime] = useState('07:00')
  const [days, setDays] = useState<number[]>([0, 1, 2, 3, 4, 5, 6])
  const [allowedPackages, setAllowedPackages] = useState<string[]>([])
  const [working, setWorking] = useState(false)
  const [error, setError] = useState<string | null>(null)

  function toggleDay(day: number) {
    setDays((current) =>
      current.includes(day) ? current.filter((value) => value !== day) : [...current, day].sort(),
    )
  }

  function toggleApp(packageName: string) {
    setAllowedPackages((current) =>
      current.includes(packageName)
        ? current.filter((value) => value !== packageName)
        : [...current, packageName],
    )
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError(null)
    setWorking(true)
    try {
      await onCreate({
        schedule_type: type,
        days_of_week: days,
        start_time: startTime,
        end_time: endTime,
        allowed_packages: allowedPackages,
        enabled: true,
      })
      setAllowedPackages([])
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not create this schedule.')
    } finally {
      setWorking(false)
    }
  }

  return (
    <form className="schedule-form" onSubmit={(event) => void submit(event)}>
      <div className="schedule-form-grid">
        <label className="field-label">
          Schedule
          <select value={type} onChange={(event) => setType(event.target.value as ScheduleType)}>
            <option value="BEDTIME">Bedtime</option>
            <option value="SCHOOL">School hours</option>
          </select>
        </label>
        <label className="field-label">
          Starts
          <input type="time" required value={startTime} onChange={(event) => setStartTime(event.target.value)} />
        </label>
        <label className="field-label">
          Ends
          <input type="time" required value={endTime} onChange={(event) => setEndTime(event.target.value)} />
        </label>
      </div>
      <fieldset className="schedule-days">
        <legend className="field-caption">Repeat on</legend>
        <div className="weekday-row">
          {weekdays.map((day, index) => (
            <label className="weekday-option" key={day}>
              <input type="checkbox" checked={days.includes(index)} onChange={() => toggleDay(index)} />
              <span>{day}</span>
            </label>
          ))}
        </div>
      </fieldset>
      <fieldset className="schedule-allowed-apps">
        <legend className="field-caption">Allowed apps during this window</legend>
        {apps.length === 0 ? (
          <p className="field-hint">Sync installed apps to choose allowances. Essential phone and emergency access always remains available.</p>
        ) : (
          <div className="allowed-app-list">
            {apps.map((app) => (
              <label className="allowed-app-option" key={app.package_name}>
                <input
                  type="checkbox"
                  checked={allowedPackages.includes(app.package_name)}
                  onChange={() => toggleApp(app.package_name)}
                />
                <span>{app.app_name}</span>
              </label>
            ))}
          </div>
        )}
      </fieldset>
      {error && <div className="form-alert error-alert" role="alert">{error}</div>}
      <button type="submit" className="secondary-button" disabled={working || days.length === 0}>
        <Plus size={16} /> {working ? 'Creating…' : 'Add schedule'}
      </button>
    </form>
  )
}

export function RuleControls({
  apps,
  schedules,
  schedulesState,
  schedulesError,
  isLocked,
  lockState,
  lockError,
  ageGroup,
  onCreateSchedule,
  onToggleSchedule,
  onDeleteSchedule,
  onSetLocked,
  onSetAgeGroup,
}: RuleControlsProps) {
  const [workingScheduleId, setWorkingScheduleId] = useState<number | null>(null)
  const [workingAction, setWorkingAction] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)

  async function toggleSchedule(schedule: Schedule) {
    setActionError(null)
    setWorkingScheduleId(schedule.id)
    try {
      await onToggleSchedule(schedule.id, !schedule.enabled)
    } catch (cause) {
      setActionError(cause instanceof Error ? cause.message : 'Could not update this schedule.')
    } finally {
      setWorkingScheduleId(null)
    }
  }

  async function deleteSchedule(scheduleId: number) {
    setActionError(null)
    setWorkingScheduleId(scheduleId)
    try {
      await onDeleteSchedule(scheduleId)
    } catch (cause) {
      setActionError(cause instanceof Error ? cause.message : 'Could not delete this schedule.')
    } finally {
      setWorkingScheduleId(null)
    }
  }

  async function setLocked(nextLocked: boolean) {
    setActionError(null)
    setWorkingAction(true)
    try {
      await onSetLocked(nextLocked)
    } catch (cause) {
      setActionError(cause instanceof Error ? cause.message : 'Could not update the instant lock.')
    } finally {
      setWorkingAction(false)
    }
  }

  async function setAgeGroup(nextAgeGroup: AgeGroup) {
    setActionError(null)
    setWorkingAction(true)
    try {
      await onSetAgeGroup(nextAgeGroup)
    } catch (cause) {
      setActionError(cause instanceof Error ? cause.message : 'Could not update the age group.')
    } finally {
      setWorkingAction(false)
    }
  }

  return (
    <section className="panel rule-controls-panel">
      <div className="panel-heading">
        <div className="panel-icon amber-icon"><ShieldCheck size={19} /></div>
        <div>
          <h2>Schedules &amp; family controls</h2>
          <p>These parent-set rules are enforced on the child&apos;s device.</p>
        </div>
      </div>

      {actionError && <div className="form-alert error-alert" role="alert">{actionError}</div>}

      <div className="control-row">
        <div className="control-copy">
          <div className="control-title">
            <LockKeyhole size={17} />
            <strong>Instant lock</strong>
          </div>
          <span>
            {isLocked === null
              ? 'Lock status has not been shared. Lock now to apply it; emergency access remains available.'
              : isLocked
                ? 'The device is currently locked. Emergency access remains available.'
                : 'The device is not currently locked. Emergency access remains available.'}
          </span>
          {(lockState === 'error' || lockState === 'paused') && (
            <span className="field-error" role="alert">{lockError ?? 'Instant lock status is unavailable.'}</span>
          )}
        </div>
        {lockState === 'loading' ? (
          <span className="field-caption">Loading…</span>
        ) : lockState === 'error' || lockState === 'paused' || isLocked === null ? (
          <button
            type="button"
            className="toggle-button"
            disabled={workingAction || lockState === 'error' || lockState === 'paused'}
            onClick={() => void setLocked(true)}
          >
            Lock now
          </button>
        ) : (
          <button
            type="button"
            className={isLocked ? 'toggle-button enabled' : 'toggle-button'}
            aria-pressed={isLocked}
            disabled={workingAction}
            onClick={() => void setLocked(!isLocked)}
          >
            {isLocked ? 'Unlock device' : 'Lock now'}
          </button>
        )}
      </div>

      <div className="control-row age-group-row">
        <div className="control-copy">
          <strong>Child age group</strong>
          <span>Sets an age-appropriate starting point without changing the Family Agreement.</span>
        </div>
        <label className="sr-only" htmlFor="age-group-select">Child age group</label>
        <select
          id="age-group-select"
          className="compact-select"
          value={ageGroup ?? ''}
          disabled={workingAction}
          onChange={(event) => {
            if (event.target.value) void setAgeGroup(event.target.value as AgeGroup)
          }}
        >
          <option value="" disabled>Select age group</option>
          <option value="KIDS_6_10">Kids · 6–10</option>
          <option value="PRETEEN_11_14">Preteen · 11–14</option>
          <option value="TEEN_15_17">Teen · 15–17</option>
        </select>
      </div>

      <div className="schedule-section">
        <div className="section-title-row">
          <div>
            <h3>Recurring schedules</h3>
            <p>Choose when bedtime and school-hour rules apply.</p>
          </div>
          <Clock3 size={18} />
        </div>
        {schedulesState === 'loading' && <div className="loading-skeleton" />}
        {(schedulesState === 'error' || schedulesState === 'paused') && (
          <div className="form-alert error-alert" role="alert">{schedulesError ?? 'Schedules are unavailable.'}</div>
        )}
        {schedulesState === 'ready' && (
          <div className="schedule-list">
            {schedules.length === 0 ? (
              <div className="empty-inline">No schedules yet. Create a bedtime or school-hours window below.</div>
            ) : schedules.map((schedule) => (
              <article className={schedule.enabled ? 'schedule-card' : 'schedule-card inactive'} key={schedule.id}>
                <div className="schedule-card-copy">
                  <strong>{schedule.schedule_type === 'BEDTIME' ? 'Bedtime' : 'School hours'}</strong>
                  <span>{schedule.start_time}–{schedule.end_time} · {schedule.days_of_week.map((day) => weekdays[day]).filter(Boolean).join(', ')}</span>
                  <span>{schedule.allowed_packages.length} allowed app{schedule.allowed_packages.length === 1 ? '' : 's'} · Essential phone and emergency access always available</span>
                </div>
                <div className="schedule-actions">
                  <button
                    type="button"
                    className={schedule.enabled ? 'toggle-button enabled' : 'toggle-button'}
                    aria-pressed={schedule.enabled}
                    disabled={workingScheduleId === schedule.id}
                    onClick={() => void toggleSchedule(schedule)}
                  >
                    {schedule.enabled ? 'On' : 'Off'}
                  </button>
                  <button
                    type="button"
                    className="icon-action delete-schedule-button"
                    aria-label={`Delete ${schedule.schedule_type.toLowerCase()} schedule`}
                    disabled={workingScheduleId === schedule.id}
                    onClick={() => void deleteSchedule(schedule.id)}
                  >
                    <Trash2 size={16} />
                  </button>
                </div>
              </article>
            ))}
          </div>
        )}
        {schedulesState === 'ready' && <ScheduleCreator apps={apps} onCreate={onCreateSchedule} />}
      </div>
    </section>
  )
}
