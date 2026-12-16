import { AuthScreen } from './auth/AuthScreen'
import { useAuth } from './auth/AuthContext'

function RoleNotice({ role }: { role: 'PARENT' | 'CHILD' | 'ADMIN' }) {
  const { signOut } = useAuth()
  const admin = role === 'ADMIN'

  async function leavePortal() {
    try {
      await signOut()
    } catch {
      // Local sign-out still completes if the API is unavailable.
    }
  }

  return (
    <main className="role-notice-page">
      <section className="shell-card role-notice-card">
        <p className="shell-eyebrow">{admin ? 'System administration' : 'GuardianAI mobile app'}</p>
        <h1>{admin ? 'Admin portal coming in Milestone 10' : 'Use the GuardianAI Android app for Parent and Child accounts'}</h1>
        <button type="button" className="role-signout" onClick={() => void leavePortal()}>
          Sign out
        </button>
      </section>
    </main>
  )
}

export default function App() {
  const { session } = useAuth()
  if (!session) return <AuthScreen />
  return <RoleNotice role={session.user.role} />
}
