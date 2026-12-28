import { useEffect, useState } from 'react'
import * as stylex from '@stylexjs/stylex'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import { Button } from '@astryxdesign/core/Button'
import { SegmentedControl, SegmentedControlItem } from '@astryxdesign/core/SegmentedControl'
import { type Rank, type Filters, type Person, raceNames, roleNames, profession, fmt } from './data.ts'

type Who = Filters['who']
type Key = 'race' | 'role' | 'cls'
type Totals = [count: number, levels: number, adena: number, pvp: number, pk: number]
type Day = { day: string } & Record<
  Who,
  { sum: Totals; race: Record<string, Totals>; role: Record<string, Totals> }
>
type Pick = (key: Key, value: string) => void
const groups = { race: 'Раси', role: 'Ролі', cls: 'Професії' }
const labels = { all: 'Усі', bots: 'Боти', live: 'Гравці' }
const buckets = [
  [1, 19],
  [20, 39],
  [40, 51],
  [52, 60],
  [61, 75],
  [76, Infinity],
]
const series = { lvl: 'Рівень', adena: 'Адена', race: 'Раси', role: 'Ролі' }
const colors = [
  'rgb(105 214 187)',
  'rgb(231 193 132)',
  'rgb(157 185 252)',
  'rgb(236 158 169)',
  'rgb(187 165 240)',
]
const decimal = (n: number) => n.toLocaleString('uk-UA', { maximumFractionDigits: 1 })
const percent = (n: number, total: number) => (total ? decimal((n * 100) / total) + '%' : '—')
const display = (key: Key, k: string) =>
  (key === 'race' ? raceNames[k] : key === 'role' ? roleNames[k] : profession(k)) || k || 'Невідомо'
const date = (iso: string) => iso.split('-').reverse().join('.')
const byGroup = (people: Person[], key: Key) => {
  const groups = new Map<string, Person[]>()
  for (const p of people) {
    const group = groups.get(p[key])
    if (group) group.push(p)
    else groups.set(p[key], [p])
  }
  return [...groups].sort((a, b) => b[1].length - a[1].length)
}

const s = stylex.create({
  page: {
    backgroundColor: 'rgb(16 25 36)',
    color: 'var(--color-text-primary)',
    fontVariantNumeric: 'tabular-nums',
    padding: 'var(--spacing-4)',
    height: '100%',
    minHeight: 0,
    overflow: 'auto',
    fontSize: '.875rem',
    boxSizing: 'border-box',
  },
  pair: {
    display: 'grid',
    gridTemplateColumns: 'repeat(auto-fit,minmax(min(100%,21rem),1fr))',
    gap: 'var(--spacing-4)',
  },
  panel: {
    padding: 'var(--spacing-4)',
    border: '1px solid var(--color-border)',
    borderRadius: 'var(--radius-container)',
    backgroundColor: 'rgb(22 36 51)',
    minWidth: 0,
  },
  title: {
    fontFamily: 'Georgia,serif',
    fontSize: '1.14rem',
    color: 'var(--color-text-primary)',
    lineHeight: 1.35,
    fontWeight: 500,
    margin: 0,
  },
  number: { color: 'rgb(231 193 132)', fontSize: '1.27rem', lineHeight: 1.2, fontWeight: 600 },
  muted: { fontSize: '.8rem', color: 'rgb(174 192 207)', lineHeight: 1.5, margin: 0 },
  link: {
    cursor: 'pointer',
    color: { default: 'rgb(231 193 132)', ':hover': 'var(--color-text-primary)' },
    backgroundColor: 'transparent',
    textAlign: 'start',
    fontWeight: 550,
    paddingBlock: 'var(--spacing-1)',
    border: 0,
  },
  track: {
    display: 'block',
    height: '.34rem',
    backgroundColor: 'rgb(40 60 79)',
    borderRadius: 'var(--radius-full)',
    overflow: 'hidden',
  },
  fill: { display: 'block', height: '100%', borderRadius: 'var(--radius-full)' },
  wrap: { overflow: 'auto', maxHeight: '22rem', minWidth: 0 },
  table: {
    width: '100%',
    borderCollapse: 'separate',
    borderSpacing: 0,
    whiteSpace: 'nowrap',
    fontSize: '.85rem',
    textAlign: 'right',
  },
  header: {
    position: 'sticky',
    top: 0,
    zIndex: 1,
    backgroundColor: 'rgb(22 36 51)',
    color: 'rgb(174 192 207)',
    fontSize: '.8rem',
    fontWeight: 500,
    textAlign: 'end',
    paddingBlock: 'var(--spacing-2)',
    paddingInline: 'var(--spacing-2)',
    borderBottom: '1px solid var(--color-border)',
  },
  cell: {
    paddingBlock: 'var(--spacing-2)',
    paddingInline: 'var(--spacing-2)',
    borderBottom: '1px solid var(--color-border)',
    textAlign: 'end',
  },
  left: { textAlign: 'start', paddingInlineStart: 0 },
  sort: {
    color: { default: 'inherit', ':hover': 'var(--color-text-primary)' },
    fontWeight: 'inherit',
    border: 0,
    backgroundColor: 'transparent',
    cursor: 'pointer',
    padding: 0,
  },
  row: { backgroundColor: { default: 'transparent', ':hover': 'rgb(31 49 67)' } },
  selector: {
    backgroundColor: 'rgb(16 25 36)',
    color: 'var(--color-text-primary)',
    border: '1px solid var(--color-border)',
    borderRadius: 'var(--radius-element)',
    padding: 'var(--spacing-1)',
    maxWidth: '100%',
    fontSize: '.85rem',
  },
  summary: {
    cursor: 'pointer',
    fontSize: '.88rem',
    color: 'rgb(231 193 132)',
    paddingBlock: 'var(--spacing-1)',
  },
  chart: { display: 'block', width: '100%', height: '8rem', minWidth: 0, overflow: 'visible' },
  axis: {
    display: 'flex',
    flexDirection: 'column',
    justifyContent: 'space-between',
    alignItems: 'end',
    height: '8rem',
    fontSize: '.73rem',
    color: 'rgb(174 192 207)',
    whiteSpace: 'nowrap',
  },
})

function SelectGroup<T extends string>({
  options,
  value,
  change,
  label,
}: {
  options: Record<T, string>
  value: T
  change: (key: T) => void
  label: string
}) {
  return (
    <SegmentedControl label={label} size="sm" value={value} onChange={(v) => change(v as T)}>
      {(Object.keys(options) as T[]).map((k) => (
        <SegmentedControlItem key={k} value={k} label={options[k]} />
      ))}
    </SegmentedControl>
  )
}

function Breakdown({ people, pick }: { people: Person[]; pick: Pick }) {
  const [key, setKey] = useState<Key>('role')
  const cols = {
    name: 'Назва',
    count: 'Кількість',
    share: 'Частка',
    lvl: 'Рівень',
    adena: 'Адена',
    pvp: 'PvP',
    pk: 'PK',
  }
  type Col = keyof typeof cols
  const [order, sort] = useState<{ key: Col; desc: boolean }>({ key: 'count', desc: true })
  const races = byGroup(people, 'race')
  const rows = byGroup(people, key)
    .map(([id, group]) => {
      const average = (field: 'lvl' | 'adena' | 'pvp' | 'pk') =>
        group.reduce((n, p) => n + p[field], 0) / group.length
      return {
        id,
        name: display(key, id),
        count: group.length,
        share: group.length / people.length,
        lvl: average('lvl'),
        adena: average('adena'),
        pvp: average('pvp'),
        pk: average('pk'),
        group,
      }
    })
    .sort(
      (a, b) =>
        (order.desc ? -1 : 1) *
        (order.key === 'name' ? a.name.localeCompare(b.name, 'uk') : a[order.key] - b[order.key]),
    )
  return (
    <section {...stylex.props(s.panel)}>
      <VStack gap={3}>
        <HStack vAlign="center" hAlign="between" wrap="wrap" gap={2}>
          <h3 {...stylex.props(s.title)}>Порівняння</h3>
          <SelectGroup options={groups} value={key} change={setKey} label="Порівняти групи" />
        </HStack>
        <p {...stylex.props(s.muted)}>
          Рівень, адена, PvP та PK у середньому на персонажа. Натисніть назву, щоб відкрити рейтинг групи.
        </p>
        <section {...stylex.props(s.wrap)}>
          <table aria-label="Порівняння груп" {...stylex.props(s.table)}>
            <thead>
              <tr>
                {(Object.keys(cols) as Col[]).map((c) => (
                  <th
                    key={c}
                    scope="col"
                    {...stylex.props(s.header, c === 'name' && s.left)}
                    aria-sort={order.key === c ? (order.desc ? 'descending' : 'ascending') : undefined}
                  >
                    <button
                      type="button"
                      {...stylex.props(s.sort)}
                      onClick={() => sort({ key: c, desc: order.key === c ? !order.desc : c !== 'name' })}
                    >
                      {cols[c]}
                      {order.key === c ? (order.desc ? ' ↓' : ' ↑') : ''}
                    </button>
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.id} {...stylex.props(s.row)}>
                  <th scope="row" {...stylex.props(s.cell, s.left)}>
                    <button type="button" {...stylex.props(s.link)} onClick={() => pick(key, r.id)}>
                      {r.name}
                    </button>
                  </th>
                  <td {...stylex.props(s.cell)}>{fmt(r.count)}</td>
                  <td {...stylex.props(s.cell)}>{percent(r.count, people.length)}</td>
                  <td {...stylex.props(s.cell)}>{decimal(r.lvl)}</td>
                  <td {...stylex.props(s.cell)}>{fmt(Math.round(r.adena))}</td>
                  <td {...stylex.props(s.cell)}>{decimal(r.pvp)}</td>
                  <td {...stylex.props(s.cell)}>{decimal(r.pk)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
        {key !== 'race' && (
          <details>
            <summary {...stylex.props(s.summary)}>
              Частка кожної {key === 'role' ? 'ролі' : 'професії'} у межах раси
            </summary>
            <section {...stylex.props(s.wrap)}>
              <table {...stylex.props(s.table)}>
                <thead>
                  <tr>
                    <th {...stylex.props(s.header, s.left)}>{groups[key]}</th>
                    {races.map(([k]) => (
                      <th key={k} {...stylex.props(s.header)}>
                        {display('race', k)}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {rows.map((r) => (
                    <tr key={r.id}>
                      <th scope="row" {...stylex.props(s.cell, s.left)}>
                        {r.name}
                      </th>
                      {races.map(([race, group]) => (
                        <td key={race} {...stylex.props(s.cell)}>
                          {percent(r.group.filter((p) => p.race === race).length, group.length)}
                        </td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>
          </details>
        )}
      </VStack>
    </section>
  )
}

function Daily({ days, who }: { days: Day[]; who: Who }) {
  const dimensions = ['race', 'role'] as const
  const fields = dimensions.flatMap((k) =>
    Object.keys(k === 'race' ? raceNames : roleNames).map((id) => ({ k, id })),
  )
  return (
    <details {...stylex.props(s.panel)}>
      <summary {...stylex.props(s.summary)}>Історія за днями</summary>
      <section {...stylex.props(s.wrap)}>
        <table aria-label="Статистика за днями" {...stylex.props(s.table)}>
          <thead>
            <tr>
              {[
                'Дата',
                'Кількість',
                'Сер. рівень',
                'Сер. адена',
                'PvP',
                'PK',
                ...fields.map(({ k, id }) => display(k, id)),
              ].map((name, i) => (
                <th key={i} {...stylex.props(s.header)}>
                  {name}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {[...days].reverse().map((d) => {
              const g = d[who],
                [n, lvl, adena, pvp, pk] = g.sum
              return (
                <tr key={d.day} {...stylex.props(s.row)}>
                  {[
                    date(d.day),
                    fmt(n),
                    n ? decimal(lvl / n) : '—',
                    n ? fmt(Math.round(adena / n)) : '—',
                    fmt(pvp),
                    fmt(pk),
                    ...fields.map(({ k, id }) => percent(g[k][id]?.[0] ?? 0, n)),
                  ].map((text, i) => (
                    <td key={i} {...stylex.props(s.cell)}>
                      {text}
                    </td>
                  ))}
                </tr>
              )
            })}
          </tbody>
        </table>
      </section>
    </details>
  )
}

function Trend({ days, who }: { days: Day[]; who: Who }) {
  const [metric, setMetric] = useState<keyof typeof series>('lvl')
  const [race, setRace] = useState(Object.keys(raceNames)[0]),
    [role, setRole] = useState(Object.keys(roleNames)[0])
  const [hover, setHover] = useState<number | null>(null)
  const share = metric === 'race' || metric === 'role'
  const dim = metric === 'race' ? race : role
  const data = days.map((d) => {
    const group = d[who],
      count = group.sum[0]
    const total = share ? (group[metric][dim]?.[0] ?? 0) * 100 : group.sum[metric === 'lvl' ? 1 : 2]
    return { date: date(d.day), time: Date.parse(d.day + 'T00:00:00Z'), value: count ? total / count : null }
  })
  const last = data.length - 1,
    active = hover !== null && data[hover] ? hover : last
  const span = data[last].time - data[0].time,
    peak = Math.max(1, ...data.map((p) => p.value ?? 0))
  const x = (i: number) => (span ? 6 + (388 * (data[i].time - data[0].time)) / span : 200)
  const y = (value: number) => 108 - (value / peak) * 100
  const format = (v: number | null) =>
    v === null ? '—' : metric === 'adena' ? fmt(Math.round(v)) : decimal(v) + (share ? '%' : '')
  const line = data
    .map(({ time, value }, i) => {
      if (value === null) return ''
      const joined = i > 0 && data[i - 1].value !== null && time - data[i - 1].time <= 86400000
      return (joined ? 'L' : 'M') + x(i) + ' ' + y(value)
    })
    .join(' ')
  return (
    <VStack gap={2}>
      <HStack vAlign="center" hAlign="between" wrap="wrap" gap={2}>
        <h3 {...stylex.props(s.title)}>Динаміка</h3>
        <SelectGroup options={series} value={metric} change={setMetric} label="Показник за днями" />
      </HStack>
      <HStack vAlign="center" hAlign="between" gap={1} wrap="wrap">
        {share ? (
          <select
            aria-label={metric === 'race' ? 'Частка раси' : 'Частка ролі'}
            {...stylex.props(s.selector)}
            value={dim}
            onChange={(e) => (metric === 'race' ? setRace : setRole)(e.target.value)}
          >
            {Object.entries(metric === 'race' ? raceNames : roleNames).map(([id, name]) => (
              <option key={id} value={id}>
                {name}
              </option>
            ))}
          </select>
        ) : (
          <small {...stylex.props(s.muted)}>
            {metric === 'lvl' ? 'Середній рівень' : 'Адена на персонажа'}
          </small>
        )}
        <strong {...stylex.props(s.number)}>{format(data[active].value)}</strong>
      </HStack>
      <HStack gap={2} vAlign="center">
        <aside {...stylex.props(s.axis)} aria-hidden>
          {[peak, peak / 2, 0].map((v) => (
            <small key={v}>
              {metric === 'adena'
                ? Intl.NumberFormat('uk-UA', { notation: 'compact', maximumFractionDigits: 1 }).format(v)
                : format(v)}
            </small>
          ))}
        </aside>
        <svg
          {...stylex.props(s.chart)}
          role="img"
          aria-label={series[metric] + ', ' + data[active].date + ' — ' + format(data[active].value)}
          viewBox="0 0 400 116"
          preserveAspectRatio="none"
          onPointerLeave={() => setHover(null)}
          onPointerMove={(e) => {
            const rect = e.currentTarget.getBoundingClientRect(),
              px = ((e.clientX - rect.left) * 400) / rect.width
            setHover(
              data.reduce((best, _, i) => (Math.abs(x(i) - px) < Math.abs(x(best) - px) ? i : best), 0),
            )
          }}
        >
          {[8, 33, 58, 83, 108].map((c) => (
            <path key={c} d={'M0 ' + c + 'H400'} stroke="currentColor" opacity=".09" />
          ))}
          <path
            d={line}
            fill="none"
            stroke={colors[0]}
            strokeLinecap="round"
            strokeLinejoin="round"
            strokeWidth="2.3"
            vectorEffect="non-scaling-stroke"
          />
          <path d={'M' + x(active) + ' 8V108'} stroke="currentColor" strokeDasharray="3 4" opacity=".45" />
          {data.map(({ value, date }, i) =>
            value === null ? null : (
              <circle
                key={date}
                cx={x(i)}
                cy={y(value)}
                r={active === i ? 4.5 : 2.5}
                fill={colors[active === i ? 1 : 0]}
              >
                <title>
                  {date} · {format(value)}
                </title>
              </circle>
            ),
          )}
        </svg>
      </HStack>
      <HStack hAlign="between" vAlign="center" wrap="wrap" gap={1}>
        {last > 0 && <small {...stylex.props(s.muted)}>{data[0].date}</small>}
        {active !== 0 && active !== last && <strong>{data[active].date}</strong>}
        <small {...stylex.props(s.muted)}>{data[last].date}</small>
      </HStack>
      <small {...stylex.props(s.muted)}>
        {last
          ? 'Розриви лінії позначають дні без даних.'
          : 'Перший запис. Лінія з’явиться після наступної доби.'}
      </small>
    </VStack>
  )
}

export function Statistics({ rank, onFilter }: { rank: Rank; onFilter: (values: Partial<Filters>) => void }) {
  const [who, setWho] = useState<Who>('all')
  const [days, setDays] = useState<Day[]>()
  const [failed, setFailed] = useState(false)
  const [retry, setRetry] = useState(0)
  useEffect(() => {
    const controller = new AbortController()
    let timer: number
    async function load() {
      try {
        const response = await fetch('api/rank/history', {
          signal: AbortSignal.any([controller.signal, AbortSignal.timeout(15000)]),
        })
        const result = await response.json()
        if (controller.signal.aborted) return
        if (!response.ok || !Array.isArray(result.days)) throw Error()
        const rows: Day[] = result.days.filter(
          (d: Day) =>
            d &&
            Number.isFinite(Date.parse(d.day)) &&
            (['all', 'bots', 'live'] as const).every(
              (k) => Array.isArray(d[k]?.sum) && d[k].race && d[k].role,
            ),
        )
        setDays(rows.sort((a, b) => a.day.localeCompare(b.day)))
        setFailed(false)
      } catch {
        if (!controller.signal.aborted) setFailed(true)
      }
      if (!controller.signal.aborted) timer = window.setTimeout(load, 60000)
    }
    void load()
    return () => {
      controller.abort()
      window.clearTimeout(timer)
    }
  }, [retry])
  const people = rank.people.filter((p) => who === 'all' || p.human === (who === 'live'))
  const races = byGroup(people, 'race')
  const pick: Pick = (key, id) =>
    onFilter({ who, race: '', role: '', cls: '', clan: '', query: '', online: false, [key]: id })
  return (
    <section {...stylex.props(s.page)} aria-label="Статистика світу">
      <VStack gap={4}>
        <HStack vAlign="center" hAlign="between" wrap="wrap" gap={2}>
          <SelectGroup options={labels} value={who} change={setWho} label="Персонажі у статистиці" />
          <p {...stylex.props(s.muted)}>Персонажів у вибірці · {fmt(people.length)}</p>
        </HStack>
        <section {...stylex.props(s.pair)}>
          <section {...stylex.props(s.panel)}>
            <VStack gap={3}>
              <h3 {...stylex.props(s.title)}>Раси Адена</h3>
              {!people.length && <p {...stylex.props(s.muted)}>У цій групі немає персонажів.</p>}
              {races.map(([id, group], i) => (
                <VStack key={id} gap={1}>
                  <HStack vAlign="center" hAlign="between" gap={2}>
                    <button type="button" {...stylex.props(s.link)} onClick={() => pick('race', id)}>
                      {display('race', id)}
                    </button>
                    <small {...stylex.props(s.muted)}>
                      {fmt(group.length)} · {percent(group.length, people.length)}
                    </small>
                  </HStack>
                  <i {...stylex.props(s.track)} aria-hidden>
                    <i
                      {...stylex.props(s.fill)}
                      style={{
                        width: (100 * group.length) / people.length + '%',
                        backgroundColor: colors[i % colors.length],
                      }}
                    />
                  </i>
                </VStack>
              ))}
            </VStack>
          </section>
          <section {...stylex.props(s.panel)}>
            {failed && (
              <HStack vAlign="center" hAlign="between" gap={2} wrap="wrap">
                <p role="alert" {...stylex.props(s.muted)}>
                  Не вдалося оновити історію.
                </p>
                <Button
                  label="Повторити"
                  size="sm"
                  onClick={() => {
                    setFailed(false)
                    setRetry((n) => n + 1)
                  }}
                />
              </HStack>
            )}
            {days?.length ? (
              <Trend days={days} who={who} />
            ) : (
              !failed && (
                <p role="status" {...stylex.props(s.muted)}>
                  {days ? 'Ще немає щоденних записів.' : 'Завантажую історію…'}
                </p>
              )
            )}
          </section>
        </section>
        {people.length > 0 && (
          <>
            <Breakdown people={people} pick={pick} />
            <section {...stylex.props(s.panel)}>
              <VStack gap={3}>
                <h3 {...stylex.props(s.title)}>Рівні в межах раси</h3>
                <section {...stylex.props(s.wrap)}>
                  <table aria-label="Рівні за расами" {...stylex.props(s.table)}>
                    <thead>
                      <tr>
                        <th {...stylex.props(s.header, s.left)}>Раса</th>
                        {buckets.map(([a, b]) => (
                          <th key={a} {...stylex.props(s.header)}>
                            {a}
                            {Number.isFinite(b) ? '–' + b : '+'}
                          </th>
                        ))}
                      </tr>
                    </thead>
                    <tbody>
                      {races.map(([id, group]) => (
                        <tr key={id}>
                          <th scope="row" {...stylex.props(s.cell, s.left)}>
                            <button type="button" {...stylex.props(s.link)} onClick={() => pick('race', id)}>
                              {display('race', id)}
                            </button>
                          </th>
                          {buckets.map(([a, b]) => {
                            const n = group.filter((p) => p.lvl >= a && p.lvl <= b).length
                            return (
                              <td
                                key={a}
                                {...stylex.props(s.cell)}
                                style={{
                                  backgroundColor: 'rgb(54 156 147 / ' + (n / group.length) * 0.55 + ')',
                                }}
                              >
                                {n ? (
                                  <>
                                    {fmt(n)}
                                    <br />
                                    <small>{percent(n, group.length)}</small>
                                  </>
                                ) : (
                                  '—'
                                )}
                              </td>
                            )
                          })}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </section>
              </VStack>
            </section>
          </>
        )}
        {!!days?.length && <Daily days={days} who={who} />}
      </VStack>
    </section>
  )
}
