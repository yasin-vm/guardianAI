import { AdminDashboard } from './AdminDashboard'
import { AuthScreen } from './auth/AuthScreen'
import { useAuth } from './auth/AuthContext'

function RoleNotice() {
  const { signOut } = useAuth()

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
        <p className="shell-eyebrow">GuardianAI mobile app</p>
        <h1>Use the GuardianAI Android app for Parent and Child accounts</h1>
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
  if (session.user.role === 'ADMIN') return <AdminDashboard />
  return <RoleNotice />
}
