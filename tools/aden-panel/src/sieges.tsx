import * as stylex from '@stylexjs/stylex'
import { type Sieges, castleNames, moment, span } from './aden.ts'
import { Card, k, Stale, useAden, Waiting } from './kit.tsx'

const p = stylex.props
const s = stylex.create({
  facts: {
    display: 'grid',
    gridTemplateColumns: 'max-content minmax(0, 1fr)',
    columnGap: '.9rem',
    rowGap: '.35rem',
    margin: 0,
  },
  clans: { margin: 0, display: 'flex', flexWrap: 'wrap', columnGap: '.8rem', minWidth: 0 },
  left: { whiteSpace: 'nowrap' },
  name: { overflowWrap: 'anywhere' },
})

export const castleName = (name: string) => castleNames[name] ?? name
export function SiegeTime({ start, on }: { start: number; on: boolean }) {
  const left = start - Date.now()
  return on ? (
    <strong {...p(k.danger)}>Іде облога</strong>
  ) : left > 0 ? (
    <p>
      {moment(start)} · <b {...p(k.gold, s.left)}>через {span(left)}</b>
    </p>
  ) : (
    <p {...p(k.muted)}>Дату ще не призначено</p>
  )
}
function Clans({ names, none, open }: { names: string[]; none: string; open: (name: string) => void }) {
  return (
    <dd {...p(s.clans)}>
      {names.map((name) => (
        <button key={name} onClick={() => open(name)} {...p(k.link, s.name)}>
          {name}
        </button>
      ))}
      {!names.length && <em {...p(k.muted)}>{none}</em>}
    </dd>
  )
}
export function SiegesPage({ clan }: { clan: (name: string) => void }) {
  const { data, failed, reload } = useAden<Sieges>('sieges', 30000)
  if (!data) return <Waiting failed={failed} reload={reload} />
  return (
    <section {...p(k.page)}>
      <Stale failed={failed} reload={reload} />
      <section {...p(k.grid)}>
        {data.castles.map((c) => (
          <Card
            key={c.id}
            title={castleName(c.name)}
            side={
              <small {...p(k.small, c.open ? k.mint : k.muted)}>
                {c.open ? 'Реєстрація відкрита' : 'Реєстрація закрита'}
              </small>
            }
          >
            <SiegeTime start={c.start} on={c.on} />
            <dl {...p(s.facts)}>
              <dt {...p(k.muted)}>Власник</dt>
              <Clans names={c.owner ? [c.owner] : []} none="Без власника" open={clan} />
              <dt {...p(k.muted)}>Нападають</dt>
              <Clans names={c.attackers} none="Поки ніхто" open={clan} />
              <dt {...p(k.muted)}>Захищають</dt>
              <Clans names={c.defenders} none="Поки ніхто" open={clan} />
            </dl>
          </Card>
        ))}
      </section>
    </section>
  )
}
