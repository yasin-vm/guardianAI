import {
  useCallback,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react'
import { api, clearSession, readSession, storeSession, subscribeToSessionExpiry } from '../api/client'
import type { AuthResponse } from '../api/client'
import { AuthContext } from './AuthContext'

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<AuthResponse | null>(() => readSession())
  const [notice, setNotice] = useState<string | null>(null)

  useEffect(
    () => subscribeToSessionExpiry(() => {
      setSession(null)
      setNotice('Your session expired. Please sign in again.')
    }),
    [],
  )

  const signIn = useCallback(async (email: string, password: string) => {
    const nextSession = await api.login(email, password)
    storeSession(nextSession)
    setNotice(null)
    setSession(nextSession)
  }, [])

  const registerParent = useCallback(
    async (name: string, email: string, password: string, familyName: string) => {
      const nextSession = await api.registerParent(name, email, password, familyName)
      storeSession(nextSession)
      setNotice(null)
      setSession(nextSession)
    },
    [],
  )

  const signOut = useCallback(async () => {
    try {
      await api.logout()
    } catch (error) {
      setNotice('You are signed out on this device, but server token revocation could not be confirmed.')
      throw error
    } finally {
      clearSession()
      setSession(null)
    }
  }, [])

  const value = useMemo(
    () => ({ session, notice, signIn, registerParent, signOut }),
    [session, notice, signIn, registerParent, signOut],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
