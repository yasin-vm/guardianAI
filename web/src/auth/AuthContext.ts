import { createContext, useContext } from 'react'
import type { AuthResponse } from '../api/client'

export interface AuthContextValue {
  session: AuthResponse | null
  notice: string | null
  signIn: (email: string, password: string) => Promise<void>
  registerParent: (name: string, email: string, password: string, familyName: string) => Promise<void>
  signOut: () => Promise<void>
}

export const AuthContext = createContext<AuthContextValue | null>(null)

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext)
  if (!context) throw new Error('useAuth must be used within AuthProvider')
  return context
}
