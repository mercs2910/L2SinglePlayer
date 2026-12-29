import type { ReactNode } from 'react'
import * as stylex from '@stylexjs/stylex'
import { Button } from '@astryxdesign/core/Button'
import { ProgressBar } from '@astryxdesign/core/ProgressBar'
import { type DiaryDay, type Mate, type Spot, type Today as World, playerQuery, span } from './aden.ts'
import { Happenings } from './chronicle.tsx'
import { fmt, profession } from './data.ts'
import { Card, ItemIcon, k, Stale, useAden, Waiting } from './kit.tsx'
import { castleName, SiegeTime } from './sieges.tsx'

const p = stylex.props
const s = stylex.create({
  hero: {
    display: 'grid',
    columnGap: '2rem',
    rowGap: '1rem',
    alignItems: 'start',
    gridTemplateColumns: 'repeat(auto-fit, minmax(min(100%, 19rem), 1fr))',
  },
  part: { display: 'grid', gap: '.7rem', minWidth: 0 },
  column: { display: 'grid', gap: '1rem', minWidth: 0 },
  name: { fontSize: '1.55rem', overflowWrap: 'anywhere' },
  facts: {
    display: 'grid',
    gap: '.6rem .9rem',
    gridTemplateColumns: 'repeat(auto-fill, minmax(6.4rem, 1fr))',
    margin: 0,
  },
  value: { margin: 0, fontWeight: 600, overflowWrap: 'anywhere' },
  words: { minWidth: 0, overflowWrap: 'anywhere' },
  find: { display: 'flex', alignItems: 'center', gap: '.5rem' },
  amber: { color: 'rgb(255 191 105)' },
  aside: { flexShrink: 0, textAlign: 'end' },
  sub: { fontFamily: 'inherit', fontWeight: 600, fontSize: '.8rem' },
})

function Fact({ name, children }: { name: string; children: ReactNode }) {
  return (
    <section>
      <dt {...p(k.muted, k.small)}>{name}</dt>
      <dd {...p(s.value)}>{children}</dd>
    </section>
  )
}
function Result({ day }: { day: DiaryDay | null }) {
  if (!day) return <p {...p(k.muted)}>Сьогодні пригод ще не було.</p>
  const adena = day.adena - day.adenaFrom
  const best = day.loot.reduce<DiaryDay['loot'][number] | null>(
    (a, b) => (a && a.value >= b.value ? a : b),
    null,
  )
  return (
    <>
      <dl {...p(s.facts)}>
        <Fact name="Нових рівнів">{day.level - day.levelFrom}</Fact>
        <Fact name="У грі">{span(day.minutes * 60_000)}</Fact>
        <Fact name="Убито ворогів">{fmt(day.kills)}</Fact>
        <Fact name="Смертей">{fmt(day.deaths)}</Fact>
        <Fact name="Зміна адени">{(adena > 0 ? '+' : '') + fmt(adena)}</Fact>
      </dl>
      {best && (
        <p {...p(s.find)}>
          <ItemIcon icon={best.icon} />
          <b {...p(s.words)}>
            <small {...p(k.muted, k.small)}>Найкраща знахідка: </small>
            {best.enchant > 0 && '+' + best.enchant + ' '}
            {best.name}
          </b>
        </p>
      )}
    </>
  )
}
function MateLine({ mate }: { mate: Mate }) {
  return (
    <li {...p(k.line)}>
      <section {...p(s.words)}>
        <b>{mate.title || mate.name}</b>{' '}
        <small {...p(k.muted, k.small)}>
          {mate.job}, {mate.level} рівень
        </small>
        {mate.low.length > 0 && <p {...p(s.amber, k.small)}>Закінчується: {mate.low.join(', ')}</p>}
      </section>
      <section {...p(s.aside)}>
        <b>HP {mate.hp}%</b>
        <p {...p(k.small, mate.hp > 0 ? k.muted : k.danger)}>{mate.state}</p>
      </section>
    </li>
  )
}
const far = (n: number) =>
  n < 4000 ? 'зовсім поруч' : n < 20000 ? 'недалеко' : n < 70000 ? 'неблизько' : 'дуже далеко'
function Spots({ spots, map }: { spots: Spot[]; map: (x: number, y: number, z: number) => void }) {
  return (
    <ul {...p(k.list)}>
      {spots.map((a) => (
        <li key={[a.name, a.x, a.y].join()} {...p(k.line)}>
          <section {...p(s.words)}>
            <b>{a.name}</b>
            <p {...p(k.muted, k.small)}>
              {a.min === a.max ? a.min : a.min + '–' + a.max} рівень · {far(a.distance)}
            </p>
          </section>
          <section {...p(s.aside)}>
            <Button size="sm" label="На мапі" onClick={() => map(a.x, a.y, a.z)} />
          </section>
        </li>
      ))}
    </ul>
  )
}
export function Today({
  go,
  map,
}: {
  go: (page: 'chronicle' | 'sieges' | 'diary') => void
  map: (x: number, y: number, z: number) => void
}) {
  const { data, failed, reload } = useAden<World>('today' + playerQuery(), 15000)
  if (!data) return <Waiting failed={failed} reload={reload} />
  const { hero, goal, crew, places, bosses, siege, events, chapter } = data
  const news = events.length > 0 || chapter
  return (
    <section {...p(k.page)}>
      <Stale failed={failed} reload={reload} />
      {hero ? (
        <section aria-label="Герой" {...p(k.card, s.hero)}>
          <section {...p(s.part)}>
            <header {...p(k.head)}>
              <h2 {...p(k.title, s.name)}>{hero.name}</h2>
              <p {...p(k.gold)}>
                {profession(hero.cls)}, {hero.level} рівень
              </p>
            </header>
            <ProgressBar
              label="Досвід до наступного рівня"
              value={hero.exp}
              hasValueLabel
              formatValueLabel={(v) => fmt(v) + '%'}
            />
            <dl {...p(s.facts)}>
              <Fact name="HP">{hero.hp}%</Fact>
              <Fact name="MP">{hero.mp}%</Fact>
              <Fact name="Адена">{fmt(hero.adena)}</Fact>
              <Fact name="Клан">{hero.clan || 'Без клану'}</Fact>
              {hero.place && <Fact name="Місце">{hero.place}</Fact>}
            </dl>
          </section>
          <section {...p(s.part)}>
            <header {...p(k.head)}>
              <h3 {...p(k.title)}>Підсумок дня</h3>
              <button onClick={() => go('diary')} {...p(k.link)}>
                Весь щоденник
              </button>
            </header>
            <Result day={data.day} />
          </section>
        </section>
      ) : (
        <p {...p(k.muted)}>Твого героя зараз немає у грі. Ось що діється у світі.</p>
      )}
      <section {...p(k.grid)}>
        {hero && (
          <section {...p(s.column)}>
            <Card title="Ціль вечора">
              {goal ? (
                <ProgressBar
                  label={goal.title}
                  value={goal.percent}
                  hasValueLabel
                  formatValueLabel={(v) => fmt(v) + '%'}
                />
              ) : (
                <p {...p(k.muted)}>Цілі ще немає. Обери її у «Штабі загону».</p>
              )}
            </Card>
            <Card title="Загін">
              {crew.length ? (
                <ul {...p(k.list)}>
                  {crew.map((mate) => (
                    <MateLine key={mate.name} mate={mate} />
                  ))}
                </ul>
              ) : (
                <p {...p(k.muted)}>Ти зараз без загону.</p>
              )}
            </Card>
          </section>
        )}
        {places.length + bosses.length > 0 && (
          <Card title="Куди піти">
            {places.length > 0 && <Spots spots={places} map={map} />}
            {bosses.length > 0 && (
              <section>
                <h3 {...p(k.gold, s.sub)}>Боси</h3>
                <Spots spots={bosses} map={map} />
              </section>
            )}
          </Card>
        )}
        {(siege || news) && (
          <section {...p(s.column)}>
            {siege && (
              <Card
                title="Найближча облога"
                side={
                  <button onClick={() => go('sieges')} {...p(k.link)}>
                    Усі облоги
                  </button>
                }
              >
                <b>{castleName(siege.castle)}</b>
                <SiegeTime start={siege.start} on={siege.on} />
              </Card>
            )}
            {news && (
              <Card title="Що нового у світі">
                {events.length > 0 && <Happenings events={events.slice(0, 5)} />}
                {chapter && (
                  <button onClick={() => go('chronicle')} {...p(k.link, s.words)}>
                    <small {...p(k.muted, k.small)}>Остання глава літопису</small>
                    <br />
                    {chapter.title}
                  </button>
                )}
              </Card>
            )}
          </section>
        )}
      </section>
    </section>
  )
}
