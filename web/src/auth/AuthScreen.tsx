import { useState, type FormEvent } from 'react'
import { ArrowRight, ShieldCheck } from 'lucide-react'
import { ApiError } from '../api/client'
import { useAuth } from './AuthContext'

export function AuthScreen() {
  const { notice, signIn, registerParent } = useAuth()
  const [mode, setMode] = useState<'login' | 'register'>('login')
  const [name, setName] = useState('')
  const [familyName, setFamilyName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError(null)
    if (password.length < 10) {
      setError('Use a password with at least 10 characters.')
      return
    }
    if (mode === 'register' && !familyName.trim()) {
      setError('Enter your family name to create your family space.')
      return
    }

    setSubmitting(true)
    try {
      if (mode === 'login') {
        await signIn(email.trim(), password)
      } else {
        await registerParent(name.trim(), email.trim(), password, familyName.trim())
      }
    } catch (cause) {
      setError(
        cause instanceof ApiError
          ? cause.message
          : 'We could not complete that request. Please try again.',
      )
    } finally {
      setSubmitting(false)
    }
  }

  const isRegister = mode === 'register'

  return (
    <main className="auth-page">
      <section className="auth-story">
        <div className="brand-lockup">
          <div className="brand-mark"><ShieldCheck size={23} strokeWidth={2.2} /></div>
          <span>Guardian<span className="brand-accent">AI</span></span>
        </div>
        <div className="story-copy">
          <span className="eyebrow">A calmer way to stay connected</span>
          <h1>Guidance that grows with your family.</h1>
          <p>
            Set thoughtful boundaries, celebrate healthy habits, and keep your
            child&apos;s privacy at the heart of every decision.
          </p>
          <div className="privacy-note">
            <ShieldCheck size={19} />
            <span>Rules are parent-set. Personal data sharing stays child-controlled.</span>
          </div>
        </div>
        <div className="story-footer">A little more balance, one day at a time.</div>
      </section>

      <section className="auth-panel">
        <div className="auth-card">
          <div className="auth-tabs" role="tablist" aria-label="Account options">
            <button
              className={!isRegister ? 'auth-tab active' : 'auth-tab'}
              type="button"
              onClick={() => { setMode('login'); setError(null) }}
            >
              Sign in
            </button>
            <button
              className={isRegister ? 'auth-tab active' : 'auth-tab'}
              type="button"
              onClick={() => { setMode('register'); setError(null) }}
            >
              Create account
            </button>
          </div>

          <div className="auth-heading">
            <span className="eyebrow">{isRegister ? 'Start your family space' : 'Welcome back'}</span>
            <h2>{isRegister ? 'Create your account' : 'Sign in to GuardianAI'}</h2>
            <p>{isRegister ? 'Your family, your shared rules, your pace.' : 'Your family wellbeing space is ready when you are.'}</p>
          </div>

          {(notice || error) && (
            <div className={error ? 'form-alert error-alert' : 'form-alert'} role="alert">
              {error || notice}
            </div>
          )}

          <form onSubmit={submit} className="auth-form">
            {isRegister && (
              <>
                <label className="field-label">
                  Your name
                  <input
                    autoComplete="name"
                    value={name}
                    onChange={(event) => setName(event.target.value)}
                    required
                    maxLength={120}
                    placeholder="Jordan Lee"
                  />
                </label>
                <label className="field-label">
                  Family name
                  <input
                    value={familyName}
                    onChange={(event) => setFamilyName(event.target.value)}
                    required
                    maxLength={120}
                    placeholder="The Lee family"
                  />
                </label>
              </>
            )}
            <label className="field-label">
              Email address
              <input
                type="email"
                autoComplete="email"
                value={email}
                onChange={(event) => setEmail(event.target.value)}
                required
                placeholder="you@example.com"
              />
            </label>
            <label className="field-label">
              Password
              <input
                type="password"
                autoComplete={isRegister ? 'new-password' : 'current-password'}
                value={password}
                onChange={(event) => setPassword(event.target.value)}
                required
                minLength={10}
                maxLength={128}
                placeholder="At least 10 characters"
              />
              {isRegister && <span className="field-hint">Use at least 10 characters.</span>}
            </label>
            <button className="primary-button auth-submit" type="submit" disabled={submitting}>
              {submitting ? 'Please wait…' : isRegister ? 'Create family account' : 'Sign in'}
              {!submitting && <ArrowRight size={17} />}
            </button>
          </form>

          <p className="auth-footnote">
            Your child&apos;s sharing choices can be changed at any time in the GuardianAI app.
          </p>
        </div>
        <div className="auth-legal">Thoughtful technology. Stronger family agreements.</div>
      </section>
    </main>
  )
}
