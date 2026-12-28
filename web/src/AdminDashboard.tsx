import { useCallback, useEffect, useState } from 'react'
import { api, type AdminLogDto, type AdminSummaryDto } from './api/client'
import { useAuth } from './auth/AuthContext'

export function AdminDashboard() {
  const { signOut } = useAuth()
  const [summary, setSummary] = useState<AdminSummaryDto | null>(null)
  const [logs, setLogs] = useState<AdminLogDto[]>([])
  const [loading, setLoading] = useState(true)
  const [toggling, setToggling] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const loadData = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const [nextSummary, nextLogs] = await Promise.all([
        api.getAdminSummary(),
        api.getAdminLogs(50),
      ])
      setSummary(nextSummary)
      setLogs(nextLogs)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not load admin dashboard.')
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void loadData()
  }, [loadData])

  async function toggleAiService() {
    if (!summary || toggling) return
    setToggling(true)
    setError(null)
    try {
      const updated = await api.setAdminAiService(!summary.ai_service_enabled)
      setSummary((prev) =>
        prev ? { ...prev, ai_service_enabled: updated.ai_service_enabled } : prev,
      )
      const nextLogs = await api.getAdminLogs(50)
      setLogs(nextLogs)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not update AI service status.')
    } finally {
      setToggling(false)
    }
  }

  async function leavePortal() {
    try {
      await signOut()
    } catch {
      // Local sign-out still completes if the API is unavailable.
    }
  }

  const kpis = summary
    ? [
        { label: 'Total Users', value: summary.total_users },
        { label: 'Parents', value: summary.parents_count },
        { label: 'Children', value: summary.children_count },
        { label: 'Families', value: summary.families_count },
        { label: 'AI Calls Today', value: summary.ai_calls_today },
      ]
    : []

  return (
    <main className="min-h-screen bg-slate-50 px-6 py-8 text-slate-900">
      <div className="mx-auto max-w-5xl space-y-6">
        <header className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-indigo-600">
              GuardianAI System Administration
            </p>
            <h1 className="text-2xl font-bold tracking-tight">Aggregate Admin Portal</h1>
            <p className="text-sm text-slate-500">
              System-level metrics only. Zero per-child profiles, messages, or location data.
            </p>
          </div>
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={() => void loadData()}
              disabled={loading}
              className="rounded-lg border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-100 disabled:opacity-50"
            >
              Refresh
            </button>
            <button
              type="button"
              onClick={() => void leavePortal()}
              className="rounded-lg bg-slate-900 px-4 py-2 text-sm font-medium text-white hover:bg-slate-800"
            >
              Sign out
            </button>
          </div>
        </header>

        {error && (
          <div className="rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700">
            {error}
          </div>
        )}

        <section className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
          <div className="flex flex-wrap items-center justify-between gap-4">
            <div>
              <h2 className="text-base font-semibold">Global AI Service</h2>
              <p className="text-sm text-slate-500">
                Pause or resume Gemini-powered features across the platform.
              </p>
            </div>
            <button
              type="button"
              disabled={!summary || toggling}
              onClick={() => void toggleAiService()}
              className={`rounded-full px-5 py-2 text-sm font-semibold transition ${
                summary?.ai_service_enabled
                  ? 'bg-emerald-600 text-white hover:bg-emerald-700'
                  : 'bg-slate-300 text-slate-800 hover:bg-slate-400'
              } disabled:opacity-50`}
            >
              {toggling
                ? 'Updating...'
                : summary?.ai_service_enabled
                  ? 'AI Service: ON'
                  : 'AI Service: OFF'}
            </button>
          </div>
        </section>

        <section className="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-5">
          {loading && !summary ? (
            <p className="col-span-full text-sm text-slate-500">Loading aggregate metrics...</p>
          ) : (
            kpis.map((item) => (
              <div
                key={item.label}
                className="rounded-2xl border border-slate-200 bg-white p-4 shadow-sm"
              >
                <p className="text-xs font-medium text-slate-500">{item.label}</p>
                <p className="mt-1 text-2xl font-bold tabular-nums text-slate-900">
                  {item.value}
                </p>
              </div>
            ))
          )}
        </section>

        <section className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
          <div className="border-b border-slate-200 px-5 py-4">
            <h2 className="text-base font-semibold">System Logs</h2>
            <p className="text-xs text-slate-500">
              Sanitized audit action metadata only (no emails, names, or snippets).
            </p>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="bg-slate-50 text-xs font-semibold uppercase text-slate-500">
                <tr>
                  <th className="px-5 py-3">Time</th>
                  <th className="px-5 py-3">Action</th>
                  <th className="px-5 py-3">Resource</th>
                  <th className="px-5 py-3">Result</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {logs.length === 0 ? (
                  <tr>
                    <td colSpan={4} className="px-5 py-6 text-center text-slate-500">
                      {loading ? 'Loading logs...' : 'No audit logs recorded yet.'}
                    </td>
                  </tr>
                ) : (
                  logs.map((row) => (
                    <tr key={row.id} className="hover:bg-slate-50">
                      <td className="whitespace-nowrap px-5 py-3 text-xs text-slate-500">
                        {new Date(row.created_at).toLocaleString()}
                      </td>
                      <td className="px-5 py-3 font-medium text-slate-800">{row.action}</td>
                      <td className="px-5 py-3 text-slate-600">{row.resource}</td>
                      <td className="px-5 py-3">
                        <span
                          className={`inline-flex rounded-full px-2.5 py-0.5 text-xs font-medium ${
                            row.result === 'ALLOWED'
                              ? 'bg-emerald-50 text-emerald-700'
                              : 'bg-rose-50 text-rose-700'
                          }`}
                        >
                          {row.result}
                        </span>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </section>
      </div>
    </main>
  )
}
