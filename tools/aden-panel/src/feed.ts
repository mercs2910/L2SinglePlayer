import { useEffect, useState } from 'react'
import type { Rank, World, Presence } from './data.ts'

// The server owns the ten-minute ranking cache. Positions are much more
// volatile, so poll those separately only while the roster is visible.
export function useWorld(roster: boolean) {
  const [rank, setRank] = useState<Rank | null>(null)
  const [live, setLive] = useState<Map<string, Presence> | null>(null)
  const [problem, setProblem] = useState(false)
  const [pulse, setPulse] = useState(0)
  const [loading, setLoading] = useState(true)
  useEffect(() => {
    const active = new AbortController()
    let timer: number
    async function poll() {
      let delay = 15000
      setLoading(true)
      try {
        const res = await fetch('api/rank', {
          signal: AbortSignal.any([active.signal, AbortSignal.timeout(15000)]),
        })
        const data: Rank = await res.json()
        if (
          !res.ok ||
          !Array.isArray(data.people) ||
          !Array.isArray(data.clans) ||
          !Number.isFinite(data.updated) ||
          !Number.isFinite(data.keep)
        )
          throw Error()
        if (active.signal.aborted) return
        setRank(data)
        setProblem(false)
        delay = Math.max(5000, Math.min(data.keep, data.updated + data.keep - Date.now() + 1000))
      } catch {
        if (!active.signal.aborted) setProblem(true)
      }
      if (!active.signal.aborted) {
        setLoading(false)
        timer = window.setTimeout(poll, delay)
      }
    }
    poll()
    return () => {
      active.abort()
      clearTimeout(timer)
    }
  }, [pulse])
  useEffect(() => {
    if (!roster) return
    const active = new AbortController()
    let timer: number
    async function poll() {
      try {
        const res = await fetch('api/bots', {
          signal: AbortSignal.any([active.signal, AbortSignal.timeout(8000)]),
        })
        if (!res.ok) throw Error()
        const { players, bots }: World = await res.json()
        if (!active.signal.aborted) setLive(new Map([...players, ...bots].map((p) => [p.name, p])))
      } catch {
        if (!active.signal.aborted) setLive(null)
      }
      if (!active.signal.aborted) timer = window.setTimeout(poll, 12000)
    }
    poll()
    return () => {
      active.abort()
      clearTimeout(timer)
    }
  }, [pulse, roster])
  return { rank, live, problem, loading, reload: () => setPulse((n) => n + 1) }
}
