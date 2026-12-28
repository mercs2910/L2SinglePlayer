import { useEffect, useMemo, useState } from 'react'
import * as stylex from '@stylexjs/stylex'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Button } from '@astryxdesign/core/Button'
import { Text } from '@astryxdesign/core/Text'
import { RefreshCw, Radio, PencilLine } from 'lucide-react'
import type { CalculatorState } from './chat-build.tsx'
import { calculate, db, normalize, restoreSupporters } from './engine.ts'
import { memberText } from './format.ts'
import { partySupport, readParty, type GameParty, type GameSeat } from './game-party.ts'
import { s } from './styles.ts'

function endpoint() {
  if (typeof window === 'undefined') return null
  const { pathname, search, hostname, hash } = window.location
  if (pathname !== '/aden-dps.html' || !['127.0.0.1', 'localhost'].includes(hostname) || hash)
    return null
  const params = new URLSearchParams(search)
  const id = params.get('player')
  if (id && /^[1-9]\d{0,9}$/.test(id)) return { url: '/api/party-build?player=' + id, id: +id }
  return id === null && params.get('local') === '1' ? { url: '/api/party-build', id: undefined } : null
}

function readDraft(key: string): CalculatorState | undefined {
  try {
    const value = localStorage.getItem(key)
    if (!value) return
    const saved: CalculatorState = JSON.parse(value)
    const build = normalize(saved.build),
      pin = saved.pin && normalize(saved.pin)
    if (Number.isFinite(calculate(build).dps) && (!pin || Number.isFinite(calculate(pin).dps)))
      return { build, pin, roster: restoreSupporters(saved.roster) }
  } catch {
    /* A stale draft must not prevent opening the game. */
  }
}

// The server is read-only. Only a calculator opened from the local board
// subscribes. Standalone files and shared links stay completely offline.
export function useGameParty() {
  const [source] = useState(endpoint)
  const [party, setParty] = useState<GameParty>()
  const [selected, select] = useState(0)
  const [manual, detach] = useState(false)
  const [draft, edit] = useState<CalculatorState>()
  const [problem, warn] = useState('')
  const [tick, poll] = useState(0)
  const [busy, loading] = useState(false)
  const [updated, stamp] = useState('')
  const [version, reset] = useState(0)
  const [saved, persisted] = useState(true)
  const seat = party?.seats.find((item) => item.player.id === selected) ?? party?.seats[0]
  const key = 'aden-dps-draft-1-' + party?.self + '-' + seat?.player.id
  const [drafts, store] = useState<Record<string, CalculatorState>>({})
  const last = useMemo(() => drafts[key] ?? (party && readDraft(key)), [key, drafts, !!party])
  const current = useMemo(
    () => party && seat && { build: seat.build, roster: partySupport(party, seat.player.id), pin: null },
    [party, seat],
  )
  const state = manual ? undefined : (draft ?? current)
  useEffect(() => {
    if (!source || manual || draft) return
    const { url, id } = source
    let timer: number | undefined,
      visible = false,
      active: AbortController | undefined
    function stop() {
      window.clearTimeout(timer)
      active?.abort()
      active = undefined
    }
    async function update() {
      stop()
      if (!visible || document.hidden) return
      if (document.querySelector('[role="dialog"]')) {
        timer = window.setTimeout(update, 1500)
        return
      }
      const req = new AbortController()
      active = req
      loading(true)
      try {
        const response = await fetch(url, {
          cache: 'no-store',
          signal: AbortSignal.any([req.signal, AbortSignal.timeout(6000)]),
        })
        if (!response.ok) throw new Error()
        const data = await response.json()
        if (req.signal.aborted) return
        if (data.error === 'offline' || data.error === 'ambiguous') {
          warn(
            data.error === 'ambiguous'
              ? 'У грі кілька персонажів. Відкрий калькулятор через Alt+B потрібного героя.'
              : 'Персонаж поза грою. Після входу дані з’являться автоматично.',
          )
        } else {
          const next = readParty(data, id)
          if (document.querySelector('[role="dialog"]')) return
          setParty(next)
          select((id) => (next.seats.some((seat) => seat.player.id === id) ? id : next.self))
          stamp(new Date().toLocaleTimeString('uk-UA'))
          warn('')
        }
      } catch {
        if (!req.signal.aborted) warn('Не вдалося отримати дані групи. Повторю автоматично.')
      } finally {
        if (!req.signal.aborted) {
          loading(false)
          timer = window.setTimeout(update, 8000)
        }
      }
    }
    // A hidden calculator stays mounted to retain drafts. Resume immediately
    // when the player switches back to its tab.
    const observer = new IntersectionObserver(([entry]) => {
      visible = entry.isIntersecting
      update()
    })
    observer.observe(document.documentElement)
    document.addEventListener('visibilitychange', update)
    return () => {
      stop()
      observer.disconnect()
      document.removeEventListener('visibilitychange', update)
    }
  }, [source, tick, manual, !!draft])
  function change(next: CalculatorState) {
    edit(next)
    store((prev) => ({ ...prev, [key]: next }))
    try {
      localStorage.setItem(key, JSON.stringify(next))
      persisted(true)
    } catch {
      persisted(false)
    }
  }
  function switchMode(mode: 'manual' | 'game' | 'draft', id?: number) {
    if (id) select(id)
    detach(mode === 'manual')
    edit(mode === 'draft' ? last : undefined)
    reset((n) => n + 1)
    poll((n) => n + 1)
  }
  return {
    enabled: !!source,
    manual,
    state,
    party,
    seat,
    problem,
    busy,
    updated,
    saved,
    change,
    switchMode,
    key: (state ? key : 'manual') + '-' + version,
    draft: !!draft,
    hasDraft: !!last,
    refresh: () => poll((n) => n + 1),
  }
}
export type GameSession = ReturnType<typeof useGameParty>

const styles = stylex.create({
  names: { display: 'flex', flexWrap: 'wrap', gap: 'var(--spacing-1)' },
  seats: {
    display: 'grid',
    gridTemplateColumns: 'repeat(auto-fit,minmax(min(100%,11rem),1fr))',
    gap: 'var(--spacing-2)',
    maxHeight: '15rem',
    overflow: 'auto',
    paddingBlock: 'var(--spacing-2)',
  },
  entry: { fontSize: 'var(--font-size-sm)', overflowWrap: 'anywhere' },
  hint: { color: 'var(--color-text-secondary)', fontSize: 'var(--font-size-sm)' },
  glyph: {
    verticalAlign: 'middle',
    marginInlineEnd: 'var(--spacing-1)',
    borderRadius: 'var(--radius-inner)',
  },
  heading: { display: 'flex', alignItems: 'center', gap: 'var(--spacing-2)' },
})
const slots: Record<string, string> = {
  rhand: 'Зброя',
  lhand: 'Ліва рука',
  chest: 'Броня',
  legs: 'Ноги',
  head: 'Шолом',
  feet: 'Взуття',
  gloves: 'Рукавиці',
  lear: 'Сережка',
  rear: 'Сережка',
  lfinger: 'Каблучка',
  rfinger: 'Каблучка',
  neck: 'Намисто',
  cloak: 'Плащ',
  under: 'Сорочка',
  hair: 'Зачіска',
  hair2: 'Прикраса',
  face: 'Обличчя',
}
function Glyph({ id }: { id: number }) {
  return db.icons[id] ? (
    <img alt="" width={22} height={22} {...stylex.props(styles.glyph)} src={db.icons[id]} />
  ) : null
}
function Snapshot({ seat }: { seat: GameSeat }) {
  const { player: p, skipped } = seat
  const [query, search] = useState('')
  const skills = p.skills.filter((item) => item.name.toLowerCase().includes(query.trim().toLowerCase()))
  return (
    <details>
      <summary {...stylex.props(s.summary)}>
        З гри · Спорядження {p.equipment.length} · Вміння {p.skills.length} · Ефекти {p.effects.length}
      </summary>
      <section {...stylex.props(styles.seats)}>
        {p.equipment.map((item) => (
          <p {...stylex.props(styles.entry)} key={item.slot}>
            <small {...stylex.props(styles.hint)}>{slots[item.slot] ?? item.slot} · </small>
            {item.name}
            {item.enchant > 0 ? ' +' + item.enchant : ''}
          </p>
        ))}
      </section>
      <Text size="sm" weight="semibold">
        Активні ефекти
      </Text>
      <section {...stylex.props(styles.seats)}>
        {!p.effects.length && (
          <Text size="sm" type="supporting">
            Немає активних ефектів
          </Text>
        )}
        {p.effects.map((e, i) => (
          <p key={i} {...stylex.props(styles.entry, e.debuff ? s.down : s.up)}>
            <Glyph id={e.id} />
            {e.name} · {e.rank}
          </p>
        ))}
      </section>
      <input
        aria-label="Пошук вивчених умінь"
        placeholder="Знайти вміння…"
        {...stylex.props(s.input)}
        value={query}
        onChange={(e) => search(e.target.value)}
      />
      <section {...stylex.props(styles.seats)}>
        {skills.map((skill) => (
          <p key={skill.id} {...stylex.props(styles.entry)}>
            <Glyph id={skill.id} />
            {skill.name} · {skill.rank}{' '}
            {skill.passive && <small {...stylex.props(styles.hint)}>пасивне</small>}
          </p>
        ))}
      </section>
      <Text size="sm" type="supporting">
        Тут показано вдягнені речі та всі вміння з гри. Розрахунок враховує зброю, тип броні, бонуси
        повного комплекту, підтримувану біжутерію та відомі калькулятору вміння.
      </Text>
      {!!skipped.length && (
        <Text size="sm" xstyle={s.gold}>
          Поза розрахунком · {skipped.join(', ')}
        </Text>
      )}
    </details>
  )
}

export function GameBar({ game: g }: { game: GameSession }) {
  if (!g.enabled) return null
  const { party, seat } = g
  return (
    <VStack gap={2} xstyle={s.levelBar}>
      <HStack gap={2} vAlign="center" wrap="wrap" hAlign="between">
        <VStack gap={1}>
          <strong {...stylex.props(styles.heading, g.draft || g.manual || g.problem ? s.gold : s.up)}>
            {g.draft || g.manual ? <PencilLine size={16} /> : <Radio size={16} />}
            {g.manual
              ? 'Ручний білд'
              : g.draft
                ? 'Чернетка · ' + seat?.player.name
                : seat
                  ? seat.player.name + ' · ' + memberText(seat.build)
                  : 'Мій персонаж'}
          </strong>
          <Text size="sm" type="supporting">
            {g.manual
              ? 'Окрема збірка з цього браузера'
              : g.draft
                ? 'Автооновлення призупинено. Зміни діють тільки в калькуляторі.'
                : g.problem
                  ? g.problem + (seat ? ' Показано дані на ' + g.updated + '.' : '')
                  : seat
                    ? 'У групі ' +
                      party!.seats.length +
                      ' · ' +
                      g.updated +
                      ' · ' +
                      db.weapons[seat.build.weapon].name +
                      (seat.build.enchant ? ' +' + seat.build.enchant : '')
                    : 'Отримую склад групи…'}
          </Text>
        </VStack>
        <HStack gap={1} wrap="wrap">
          {g.draft || g.manual ? (
            <Button label="Взяти з гри" size="sm" onClick={() => g.switchMode('game')} />
          ) : (
            <Button
              size="sm"
              label="Оновити"
              icon={<RefreshCw size={14} />}
              isDisabled={g.busy}
              onClick={g.refresh}
            />
          )}
          {g.hasDraft && !g.draft && !g.manual && (
            <Button size="sm" label="Моя чернетка" onClick={() => g.switchMode('draft')} />
          )}
          {!g.manual && (
            <Button size="sm" variant="ghost" label="Вручну" onClick={() => g.switchMode('manual')} />
          )}
        </HStack>
      </HStack>
      {!g.manual && seat && party && (
        <>
          {party.seats.length > 1 && (
            <nav aria-label="Моя група" {...stylex.props(styles.names)}>
              {party.seats.map(({ player: p }) => (
                <Button
                  key={p.id}
                  label={p.name + ' · ' + p.level}
                  variant={p.id === seat.player.id ? 'primary' : 'secondary'}
                  size="sm"
                  onClick={() => {
                    if (p.id !== seat.player.id) g.switchMode('game', p.id)
                  }}
                />
              ))}
            </nav>
          )}
          <Snapshot key={seat.player.id} seat={seat} />
          {!g.saved && (
            <Text xstyle={s.gold} size="sm">
              Чернетка доступна лише у відкритому вікні.
            </Text>
          )}
        </>
      )}
    </VStack>
  )
}
