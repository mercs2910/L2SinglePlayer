import { useState } from 'react'
import * as stylex from '@stylexjs/stylex'
import { type Diary, type DiaryDay, type Find, playerQuery } from './aden.ts'
import { fmt } from './data.ts'
import { Card, ItemIcon, Stale, Waiting, k, useAden } from './kit.tsx'

const p = stylex.props
const c = stylex.create({
  /** The theme gives a bare p its own font, one without Ukrainian letters. */
  text: { margin: 0, font: 'inherit', color: 'inherit', overflowWrap: 'anywhere' },
  tiles: {
    display: 'grid',
    gridTemplateColumns: 'repeat(auto-fit, minmax(7.2rem, 1fr))',
    gap: '.9rem',
  },
  value: {
    display: 'block',
    fontSize: '1.3rem',
    fontWeight: 600,
    lineHeight: 1.3,
    fontVariantNumeric: 'normal',
  },
  facts: { display: 'flex', flexWrap: 'wrap', columnGap: '1.6rem', rowGap: '.3rem' },
  sub: { fontFamily: 'inherit', fontWeight: 600, fontSize: '.82rem' },
  item: { display: 'flex', alignItems: 'center', gap: '.6rem', minWidth: 0 },
  end: { textAlign: 'end' },
  plot: { display: 'flex', gap: '.6rem' },
  axis: {
    display: 'flex',
    flexDirection: 'column',
    justifyContent: 'space-between',
    textAlign: 'end',
    height: '9rem',
    fontSize: '.73rem',
    lineHeight: '1rem',
    whiteSpace: 'nowrap',
  },
  chart: { display: 'block', flex: 1, minWidth: 0, width: '100%', height: '9rem', overflow: 'visible' },
})
const dayMs = 86400000
const compact = new Intl.NumberFormat('uk-UA', { notation: 'compact', maximumFractionDigits: 1 })
const line = 'rgb(105 214 187)'
export const dayName = (day: string) =>
  new Date(day + 'T00:00:00').toLocaleDateString('uk-UA', { day: 'numeric', month: 'long' })

/** One value a day. The line joins only neighbouring days: a day without a record stays a gap. */
export function DayChart({
  label,
  rows,
  from = 0,
}: {
  label: string
  /** Oldest day first; `range` is the lowest and the highest value of the day. */
  rows: { day: string; value: number; range?: [low: number, high: number] }[]
  /** The bottom of the scale. */
  from?: number
}) {
  const [hover, setHover] = useState<number | null>(null)
  const last = rows.length - 1,
    active = hover !== null && rows[hover] ? hover : last
  const highest = Math.max(from + 1, ...rows.map((r) => r.range?.[1] ?? r.value))
  // The top of a long scale is a round number: 1 730 000 -> 2 000 000.
  const step = 10 ** Math.floor(Math.log10(highest)) / 2,
    top = from ? highest : Math.ceil(highest / step) * step
  const ticks = [top, (top + from) / 2, from].filter((n) => !from || Number.isInteger(n))
  const time = (i: number) => Date.parse(rows[i].day + 'T00:00:00Z')
  const x = (i: number) => (last ? 2 + (96 * (time(i) - time(0))) / (time(last) - time(0)) : 50)
  const y = (n: number) => 94 - (88 * (n - from)) / (top - from)
  const text = (i: number) => dayName(rows[i].day) + ' — ' + fmt(rows[i].value)
  return (
    <Card
      title={label}
      side={
        <p {...p(c.text)}>
          <strong {...p(k.gold)}>{fmt(rows[active].value)}</strong>{' '}
          <small {...p(k.muted)}>{dayName(rows[active].day)}</small>
        </p>
      }
    >
      <section {...p(c.plot)}>
        <aside aria-hidden {...p(c.axis, k.muted)}>
          {ticks.map((n) => (
            <small key={n}>{compact.format(n)}</small>
          ))}
        </aside>
        <svg
          role="img"
          aria-label={label + ': ' + (last ? text(0) + ', ' : '') + text(last)}
          {...p(c.chart)}
          onPointerLeave={() => setHover(null)}
          onPointerMove={(e) => {
            const box = e.currentTarget.getBoundingClientRect(),
              at = ((e.clientX - box.left) * 100) / box.width
            setHover(
              rows.reduce((best, _, i) => (Math.abs(x(i) - at) < Math.abs(x(best) - at) ? i : best), 0),
            )
          }}
        >
          <rect width="100%" height="100%" fill="transparent" />
          {ticks.map((n) => (
            <line
              key={n}
              x1="0"
              x2="100%"
              y1={y(n) + '%'}
              y2={y(n) + '%'}
              stroke="currentColor"
              opacity=".12"
            />
          ))}
          <line
            x1={x(active) + '%'}
            x2={x(active) + '%'}
            y1="6%"
            y2="94%"
            stroke="currentColor"
            opacity=".35"
          />
          {rows.map(
            ({ day, range }, i) =>
              range && (
                <line
                  key={day}
                  x1={x(i) + '%'}
                  x2={x(i) + '%'}
                  y1={y(range[0]) + '%'}
                  y2={y(range[1]) + '%'}
                  stroke={line}
                  strokeWidth="8"
                  strokeLinecap="round"
                  opacity=".28"
                />
              ),
          )}
          {rows.map(
            ({ day, value }, i) =>
              i > 0 &&
              time(i) - time(i - 1) <= dayMs && (
                <line
                  key={day}
                  x1={x(i - 1) + '%'}
                  y1={y(rows[i - 1].value) + '%'}
                  x2={x(i) + '%'}
                  y2={y(value) + '%'}
                  stroke={line}
                  strokeWidth="2"
                  strokeLinecap="round"
                />
              ),
          )}
          {rows.map(({ day, value }, i) => (
            <circle
              key={day}
              cx={x(i) + '%'}
              cy={y(value) + '%'}
              r={i === active ? 5 : 3}
              fill={i === active ? 'rgb(234 199 142)' : line}
              stroke="rgb(22 36 51)"
              strokeWidth={i === active ? 2 : 0}
            />
          ))}
        </svg>
      </section>
      <footer {...p(k.head, k.muted, k.small)}>
        {last ? (
          <>
            <small>{dayName(rows[0].day)}</small>
            <small>{dayName(rows[last].day)}</small>
          </>
        ) : (
          'Поки що один день. Графік ростиме щодня.'
        )}
      </footer>
    </Card>
  )
}

const signed = (n: number) => (n > 0 ? '+' : n < 0 ? '−' : '') + fmt(Math.abs(n))
const played = (minutes: number) =>
  (minutes >= 60 ? fmt(Math.floor(minutes / 60)) + ' год ' : '') + (minutes % 60) + ' хв'
const clock = (time: number) =>
  new Date(time).toLocaleTimeString('uk-UA', { hour: '2-digit', minute: '2-digit' })

function Finds({ loot, hero }: { loot: Find[]; hero: string }) {
  return (
    <section>
      <h3 {...p(k.muted, c.sub)}>Найкращі знахідки</h3>
      <ul {...p(k.list)}>
        {loot.map((f, i) => (
          <li key={i} {...p(k.line)}>
            <p {...p(c.text, c.item)}>
              <ItemIcon icon={f.icon} />
              {f.name}
              {f.enchant > 0 && ' +' + f.enchant}
            </p>
            <p {...p(c.text, c.end, k.small)}>
              {fmt(f.value)} адени
              {f.who !== hero && <small {...p(k.muted)}> · дісталось {f.who}</small>}
            </p>
          </li>
        ))}
      </ul>
    </section>
  )
}
function Day({ day, hero, today }: { day: DiaryDay; hero: string; today: boolean }) {
  const facts = [
    ['Рівень', day.levelFrom === day.level ? day.level : day.levelFrom + ' → ' + day.level],
    [
      'Адена',
      fmt(day.adena) + (day.adena === day.adenaFrom ? '' : ` (${signed(day.adena - day.adenaFrom)})`),
    ],
    ['Монстри', fmt(day.kills)],
    ['Загибелі', fmt(day.deaths)],
  ]
  return (
    <Card
      title={(today ? 'Сьогодні, ' : '') + dayName(day.day)}
      side={<small {...p(k.muted, k.small)}>У грі {played(day.minutes)}</small>}
    >
      <ul {...p(k.list, c.facts)}>
        {facts.map(([label, value]) => (
          <li key={label}>
            <small {...p(k.muted, k.small)}>{label}</small> {value}
          </li>
        ))}
      </ul>
      {day.bosses.length > 0 && (
        <section>
          <h3 {...p(k.muted, c.sub)}>Здолані боси</h3>
          <ul {...p(k.list)}>
            {day.bosses.map((b, i) => (
              <li key={i} {...p(k.line)}>
                <p {...p(c.text, k.gold)}>{b.name}</p>
                <p {...p(c.text, c.end, k.small, k.muted)}>
                  {b.level} рівень · {clock(b.time)}
                </p>
              </li>
            ))}
          </ul>
        </section>
      )}
      {day.loot.length > 0 && <Finds loot={day.loot} hero={hero} />}
    </Card>
  )
}

export function DiaryPage() {
  const { data, failed, reload } = useAden<Diary>('diary' + playerQuery(), 30000)
  if (!data) return <Waiting failed={failed} reload={reload} />
  const days = [...data.days].sort((a, b) => a.day.localeCompare(b.day))
  if (!days.length)
    return (
      <section {...p(k.page)}>
        <Stale failed={failed} reload={reload} />
        <p role="status" {...p(c.text, k.center)}>
          {data.error
            ? 'Зайди в гру героєм, щоб побачити його щоденник.'
            : 'Щоденник почнеться, щойно ти пограєш.'}
        </p>
      </section>
    )
  const sum = (of: (d: DiaryDay) => number) => days.reduce((n, d) => n + of(d), 0)
  const last = days[days.length - 1]
  const totals = [
    ['Днів у грі', fmt(days.length)],
    ['Час у грі', played(sum((d) => d.minutes))],
    ['Рівні', signed(last.level - days[0].levelFrom)],
    ['Монстри', fmt(sum((d) => d.kills))],
    ['Боси', fmt(sum((d) => d.bosses.length))],
    ['Загибелі', fmt(sum((d) => d.deaths))],
  ]
  const now = new Date().toLocaleDateString('sv')
  return (
    <section tabIndex={0} aria-label="Щоденник героя" {...p(k.page)}>
      <Stale failed={failed} reload={reload} />
      <Card title={data.name + ': за весь час'}>
        <ul {...p(k.list, c.tiles)}>
          {totals.map(([label, value]) => (
            <li key={label}>
              <small {...p(k.muted, k.small)}>{label}</small>
              <strong {...p(c.value)}>{value}</strong>
            </li>
          ))}
        </ul>
      </Card>
      <section {...p(k.grid)}>
        <DayChart
          label="Рівень за днями"
          rows={days.map((d) => ({ day: d.day, value: d.level }))}
          from={Math.max(0, Math.min(...days.map((d) => d.level)) - 1)}
        />
        <DayChart label="Адена за днями" rows={days.map((d) => ({ day: d.day, value: d.adena }))} />
      </section>
      {days.toReversed().map((d) => (
        <Day key={d.day} day={d} hero={data.name} today={d.day === now} />
      ))}
    </section>
  )
}
