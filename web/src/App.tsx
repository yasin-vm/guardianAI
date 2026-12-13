import { ShieldCheck } from 'lucide-react'
import { AuthScreen } from './auth/AuthScreen'
import { useAuth } from './auth/AuthContext'
import { ParentPortal } from './components/ParentPortal'

function RoleNotice({ role }: { role: 'CHILD' | 'ADMIN' }) {
  const { signOut } = useAuth()
  const child = role === 'CHILD'

  async function leavePortal() {
    try {
      await signOut()
    } catch {
      // Local sign-out still completes if the API is unavailable.
    }
  }

  return (
    <main className="role-notice-page">
      <section className="panel role-notice-card">
        <div className="brand-mark role-mark"><ShieldCheck size={23} /></div>
        <span className="eyebrow">{child ? 'GuardianAI Child Mode' : 'System administration'}</span>
        <h1>{child ? 'Use the GuardianAI Android app' : 'System-Totals Admin Portal'}</h1>
        <p>
          {child
            ? 'Child accounts are managed in the GuardianAI Child Android app. Please open the app on your phone to continue.'
            : 'The Milestone 10 admin portal is coming soon. It will show system-wide totals only, never individual child records.'}
        </p>
        <button type="button" className="text-button role-signout" onClick={() => void leavePortal()}>
          Sign out
        </button>
      </section>
    </main>
  )
}

export default function App() {
  const { session } = useAuth()
  if (!session) return <AuthScreen />
  if (session.user.role === 'CHILD' || session.user.role === 'ADMIN') {
    return <RoleNotice role={session.user.role} />
  }
  return <ParentPortal />
}
