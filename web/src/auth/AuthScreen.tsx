import { useState, type FormEvent } from 'react'
import { ArrowRight, ShieldCheck } from 'lucide-react'
import { ApiError } from '../api/client'
import { useAuth } from './AuthContext'

export function AuthScreen() {
  const { notice, signIn } = useAuth()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      await signIn(email.trim(), password)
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

  return (
    <main className="shell-page">
      <section className="shell-card">
        <div className="shell-brand">
          <span className="shell-brand-mark"><ShieldCheck size={22} /></span>
          <span>GuardianAI</span>
        </div>
        <p className="shell-eyebrow">Admin Portal</p>
        <h1>Sign in to GuardianAI</h1>
        <p className="shell-copy">Sign in to access the GuardianAI Web shell.</p>

        {(notice || error) && (
          <p className={error ? 'shell-message shell-error' : 'shell-message'} role="alert">
            {error || notice}
          </p>
        )}

        <form onSubmit={submit} className="shell-form">
          <label>
            Email address
            <input
              type="email"
              autoComplete="username"
              value={email}
              onChange={(event) => setEmail(event.target.value)}
              required
            />
          </label>
          <label>
            Password
            <input
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              required
              minLength={10}
              maxLength={128}
            />
          </label>
          <button type="submit" disabled={submitting}>
            {submitting ? 'Signing in…' : 'Sign in'}
            {!submitting && <ArrowRight size={17} />}
          </button>
        </form>
      </section>
    </main>
  )
}
