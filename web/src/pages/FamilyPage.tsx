import { useEffect, useState } from 'react'
import { Check, Copy, KeyRound, Plus, Smartphone, Users } from 'lucide-react'
import type { FamilyDetails, PairingCode } from '../api/client'

interface FamilyPageProps {
  family: FamilyDetails | null
  familyError: string | null
  pairingCode: PairingCode | null
  isGenerating: boolean
  onGenerateCode: () => void
}

function useCountdown(expiresAt: string | undefined): number {
  const [now, setNow] = useState(0)

  useEffect(() => {
    if (!expiresAt) return
    const update = () => setNow(Date.now())
    const start = window.setTimeout(update, 0)
    const timer = window.setInterval(update, 1000)
    return () => {
      window.clearTimeout(start)
      window.clearInterval(timer)
    }
  }, [expiresAt])

  return expiresAt
    ? now === 0
      ? 1
      : Math.max(0, Math.ceil((new Date(expiresAt).getTime() - now) / 1000))
    : 0
}

export function FamilyPage({
  family,
  familyError,
  pairingCode,
  isGenerating,
  onGenerateCode,
}: FamilyPageProps) {
  const secondsLeft = useCountdown(pairingCode?.expires_at)
  const [copied, setCopied] = useState(false)
  const [copyError, setCopyError] = useState<string | null>(null)

  async function copyCode() {
    if (!pairingCode) return
    try {
      await navigator.clipboard.writeText(pairingCode.pairing_code)
      setCopyError(null)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1800)
    } catch {
      setCopied(false)
      setCopyError('Could not copy the code. Please select and copy it manually.')
    }
  }

  return (
    <div className="page-stack">
      <div className="page-heading">
        <div>
          <span className="eyebrow">Your family</span>
          <h1>Family &amp; pairing</h1>
          <p>Bring a child device into your family space with a single-use code.</p>
        </div>
      </div>

      {familyError && <div className="form-alert error-alert">{familyError}</div>}

      <section className="panel pairing-panel">
        <div className="panel-heading">
          <div className="panel-icon teal-icon"><KeyRound size={19} /></div>
          <div>
            <h2>Pair a child device</h2>
            <p>The six-digit code expires in 10 minutes and can be used once.</p>
          </div>
        </div>
        {pairingCode && secondsLeft > 0 ? (
          <>
            <div className="pair-code-content">
              <div className="pair-code">{pairingCode.pairing_code}</div>
              <button type="button" className="secondary-button" onClick={() => void copyCode()}>
                {copied ? <Check size={16} /> : <Copy size={16} />}
                {copied ? 'Copied' : 'Copy code'}
              </button>
              <div className="countdown-note">
                Expires in <strong>{Math.floor(secondsLeft / 60)}:{String(secondsLeft % 60).padStart(2, '0')}</strong>
              </div>
            </div>
            {copyError && <p className="inline-error" role="alert">{copyError}</p>}
          </>
        ) : (
          <button
            type="button"
            className="primary-button"
            onClick={onGenerateCode}
            disabled={isGenerating}
          >
            <Plus size={17} />
            {isGenerating ? 'Generating…' : 'Generate pairing code'}
          </button>
        )}
      </section>

      <section className="panel">
        <div className="section-title-row">
          <div className="panel-heading">
            <div className="panel-icon slate-icon"><Users size={19} /></div>
            <div>
              <h2>{family?.family_name ?? 'Family members'}</h2>
              <p>People connected to this family</p>
            </div>
          </div>
          <span className="count-badge">{family?.members.length ?? 0}</span>
        </div>
        {family?.members.length ? (
          <div className="member-list">
            {family.members.map((member) => (
              <div className="member-row" key={member.id}>
                <div className="avatar">{member.name.slice(0, 1).toUpperCase()}</div>
                <div className="member-copy">
                  <strong>{member.name}</strong>
                  <span>{member.role === 'PARENT' ? 'Parent' : member.role === 'CHILD' ? 'Child' : 'Admin'}</span>
                </div>
                <span className={member.role === 'CHILD' ? 'role-pill child-role' : 'role-pill'}>
                  {member.role}
                </span>
              </div>
            ))}
          </div>
        ) : (
          <div className="empty-inline">Family members will appear here after pairing.</div>
        )}
      </section>

      <section className="panel">
        <div className="panel-heading">
          <div className="panel-icon amber-icon"><Smartphone size={19} /></div>
          <div>
            <h2>Connected devices</h2>
            <p>Devices paired with a child account</p>
          </div>
        </div>
        {family?.devices.length ? (
          <div className="device-list">
            {family.devices.map((device) => (
              <div className="device-row" key={device.id}>
                <Smartphone size={18} />
                <div>
                  <strong>{device.device_name}</strong>
                  <span>{device.os_type} · {device.last_seen_at ? new Date(device.last_seen_at).toLocaleString() : 'Not recently seen'}</span>
                </div>
              </div>
            ))}
          </div>
        ) : (
          <div className="empty-inline">No child devices paired yet.</div>
        )}
      </section>
    </div>
  )
}
