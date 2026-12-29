import { type ReactNode, useEffect, useState } from 'react'
import * as stylex from '@stylexjs/stylex'
import { Button } from '@astryxdesign/core/Button'
import { Compass } from 'lucide-react'

const muted = 'rgb(166 186 204)',
  gold = 'rgb(234 199 142)',
  light = 'rgb(242 245 241)'
const narrow = '@media (max-width: 58rem)'
export const k = stylex.create({
  page: {
    flex: '1 1 0',
    minHeight: 0,
    overflow: 'auto',
    padding: { default: '1.2rem 1.35rem', [narrow]: '.8rem' },
    scrollbarColor: 'rgb(65 84 104) transparent',
    scrollbarWidth: 'thin',
    display: 'grid',
    alignContent: 'start',
    gap: '1rem',
    // The theme gives <p>, buttons and progress bars its own font, size and white accent. Here they follow the panel.
    '--font-family-body': '-apple-system, BlinkMacSystemFont, system-ui, sans-serif',
    '--text-body-size': '.875rem',
    '--text-body-leading': 1.45,
    '--text-label-size': '.82rem',
    '--color-accent': 'rgb(234 199 142)',
  },
  grid: {
    display: 'grid',
    gap: '1rem',
    alignItems: 'start',
    gridTemplateColumns: 'repeat(auto-fit, minmax(min(100%, 19rem), 1fr))',
  },
  card: {
    backgroundColor: 'rgb(22 36 51)',
    border: '1px solid var(--color-border)',
    borderRadius: '.75rem',
    padding: '1rem 1.1rem',
    display: 'grid',
    alignContent: 'start',
    gap: '.7rem',
    minWidth: 0,
  },
  title: {
    fontFamily: 'Georgia, "Times New Roman", serif',
    fontWeight: 500,
    fontSize: '1.12rem',
    lineHeight: 1.25,
    color: light,
  },
  head: {
    display: 'flex',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: '.6rem',
    flexWrap: 'wrap',
  },
  muted: { color: muted },
  small: { fontSize: '.78rem' },
  gold: { color: gold },
  mint: { color: 'rgb(105 214 187)' },
  danger: { color: 'rgb(250 157 149)' },
  link: {
    color: { default: 'rgb(190 209 224)', ':hover': gold },
    cursor: 'pointer',
    textAlign: 'start',
    fontWeight: 550,
  },
  center: {
    margin: 'auto',
    padding: '1rem',
    textAlign: 'center',
    display: 'grid',
    justifyItems: 'center',
    gap: '.8rem',
    color: muted,
  },
  /** One line of a list inside a card: text on the left, a value or a button on the right. */
  line: {
    display: 'flex',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: '.7rem',
    paddingBlock: '.42rem',
    borderTop: { default: '1px solid rgb(178 207 233 / 8%)', ':first-child': 'none' },
    minWidth: 0,
  },
  list: { listStyle: 'none', margin: 0, padding: 0, minWidth: 0 },
})
const p = stylex.props

/** Reads one address of the local server again and again while its page is open. The last good answer stays on an error. */
export function useAden<T extends object>(path: string, every: number) {
  const [state, set] = useState<{ path: string; data: T } | null>(null)
  const [failed, fail] = useState(false)
  const [pulse, again] = useState(0)
  useEffect(() => {
    const active = new AbortController()
    let timer: number
    async function poll() {
      try {
        const res = await fetch('api/aden/' + path, {
          signal: AbortSignal.any([active.signal, AbortSignal.timeout(15000)]),
        })
        if (!res.ok) throw Error()
        const data: T = await res.json()
        if (active.signal.aborted) return
        set({ path, data })
        fail(false)
      } catch {
        if (!active.signal.aborted) fail(true)
      }
      if (!active.signal.aborted) timer = window.setTimeout(poll, every)
    }
    void poll()
    return () => {
      active.abort()
      clearTimeout(timer)
    }
  }, [path, every, pulse])
  // An answer about another hero or clan is never shown under the new name.
  return { data: state?.path === path ? state.data : null, failed, reload: () => again((n) => n + 1) }
}

export function Card({ title, side, children }: { title: string; side?: ReactNode; children: ReactNode }) {
  return (
    <section aria-label={title} {...p(k.card)}>
      <header {...p(k.head)}>
        <h2 {...p(k.title)}>{title}</h2>
        {side}
      </header>
      {children}
    </section>
  )
}
/** The whole page before the first answer. */
export function Waiting({ failed, reload }: { failed: boolean; reload: () => void }) {
  return (
    <section role="status" {...p(k.center)}>
      <Compass size={32} {...p(k.gold)} aria-hidden />
      {failed ? 'Сервер не відповів. Можливо, він ще запускається.' : 'Завантажуємо…'}
      {failed && <Button label="Повторити" onClick={reload} />}
    </section>
  )
}
/** Above old data when the last request failed. */
export function Stale({ failed, reload }: { failed: boolean; reload: () => void }) {
  return failed ? (
    <section role="alert" {...p(k.head, k.danger, k.small)}>
      Сервер не відповідає. Показано останні дані.
      <Button label="Повторити" size="sm" onClick={reload} />
    </section>
  ) : null
}
/** An icon of the game client; an unknown one leaves no broken picture. */
export function ItemIcon({ icon }: { icon: string }) {
  const [bad, set] = useState('')
  const file = icon.replace(/^icon\./, '').toLowerCase()
  return file && bad !== file ? (
    <img
      src={'icons/' + file + '.png'}
      alt=""
      width={28}
      height={28}
      loading="lazy"
      onError={() => set(file)}
    />
  ) : null
}
