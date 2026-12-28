import { useState, useRef, useLayoutEffect } from 'react'
import * as stylex from '@stylexjs/stylex'
import { Button } from '@astryxdesign/core/Button'
import { IconButton } from '@astryxdesign/core/IconButton'
import { TextInput } from '@astryxdesign/core/TextInput'
import { HStack, VStack } from '@astryxdesign/core/Layout'
import {
  ArrowDown,
  ArrowUp,
  Shield,
  ShieldHalf,
  Skull,
  Swords,
  Coins,
  Crown,
  MapPin,
  Users,
  Flag,
  Sparkles,
  ChartNoAxesColumn,
  Anvil,
  WandSparkles,
  BowArrow,
  HandHeart,
  HeartPulse,
  ChevronLeft,
  ChevronRight,
  SlidersHorizontal,
  X,
  Search,
  UserRound,
  RefreshCw,
  UserRoundCheck,
} from 'lucide-react'
import { s } from './styles.ts'
import { Skyline } from './skyline.tsx'
import {
  type Person,
  type Clan,
  type Sort,
  type SortKey,
  type Rank,
  type Filters,
  type Presence,
  empty,
  filterPeople,
  filterClans,
  ordered,
  fmt,
  raceNames,
  roleNames,
  profession,
} from './data.ts'
const p = stylex.props
const metrics = [
  ['lvl', 'Рівень', ChartNoAxesColumn],
  ['pvp', 'PvP', Swords],
  ['pk', 'PK', Skull],
  ['adena', 'Адена', Coins],
] as const
const heads: Partial<Record<SortKey, string>> = {
  name: 'Персонаж',
  lvl: 'Рівень',
  clan: 'Клан',
  cls: 'Професія',
  race: 'Раса',
  pvp: 'PvP',
  pk: 'PK',
  adena: 'Адена',
  rep: 'Репутація',
  leader: 'Лідер',
  members: 'Учасники',
}
const heroColumns: SortKey[] = ['name', 'lvl', 'cls', 'race', 'clan', 'pvp', 'pk', 'adena']
const clanColumns: SortKey[] = ['name', 'lvl', 'leader', 'members', 'rep', 'pvp', 'pk', 'adena']
const perPage = 50
const roleIcons: Record<string, typeof Shield> = {
  tank: ShieldHalf,
  healer: HeartPulse,
  support: HandHeart,
  archer: BowArrow,
  mage: WandSparkles,
  summoner: Sparkles,
  crafter: Anvil,
  spoiler: Anvil,
}
const tint = [s.ice, s.violet, s.mint, s.gold, s.bronze, s.aqua]
const modes: Record<string, string> = {
  HUNT: 'На полюванні',
  FARM: 'Збирає ресурси',
  REST: 'Відпочиває',
  DEAD: 'Загинув',
  IDLE: 'Очікує',
  QUEST: 'Виконує квест',
  TRAVEL: 'У дорозі',
  TRADE: 'Торгує',
}
function Sigil({ row, live }: { row: Person | Clan; live: Map<string, Presence> | null }) {
  const person = 'cls' in row
  const Icon = person ? roleIcons[row.role] || (/mage|mystic/i.test(row.cls) ? WandSparkles : Swords) : Shield
  const color = person ? Object.keys(raceNames).indexOf(row.race) : row.name.charCodeAt(0)
  return (
    <i {...p(s.glyph, tint[Math.max(0, color) % tint.length])}>
      <Icon size={18} strokeWidth={1.6} aria-hidden />
      {person && live && (
        <i
          title={live.has(row.name) ? 'У грі' : 'Поза грою'}
          {...p(s.dot, live.has(row.name) ? s.mint : s.dim)}
        />
      )}
    </i>
  )
}
function Choose({
  label,
  value,
  items,
  change,
}: {
  label: string
  value: string
  items: Record<string, string>
  change: (v: string) => void
}) {
  return (
    <select {...p(s.select)} aria-label={label} value={value} onChange={(e) => change(e.target.value)}>
      <option value="">{label}</option>
      {Object.entries(items).map(([id, label]) => (
        <option key={id} value={id}>
          {label}
        </option>
      ))}
    </select>
  )
}
function Detail({
  person,
  world,
  map,
  close,
}: {
  person: Person
  world: Map<string, Presence> | null
  map: (name: string) => void
  close: () => void
}) {
  const info = world?.get(person.name)
  return (
    <section aria-label="Картка персонажа" {...p(s.details)}>
      <Sigil row={person} live={world} />
      <VStack gap={0}>
        <strong {...p(s.detailTitle)}>
          {person.name} · {person.lvl}
        </strong>
        <small {...p(s.sub)}>
          {person.human ? 'Гравець' : 'Бот'} · {roleNames[person.role] || person.role} ·{' '}
          {profession(person.cls)}
        </small>
      </VStack>
      <section {...p(s.fill)}>
        <strong {...p(info ? s.mint : s.sub)}>
          {info
            ? info.dead
              ? 'Загинув'
              : info.mode
                ? modes[info.mode] || profession(info.mode)
                : 'У грі'
            : world
              ? 'Поза грою'
              : 'Стан невідомий'}
        </strong>
        {info && (
          <p {...p(s.tiny, s.sub)}>
            {info.hp !== undefined ? 'HP ' + info.hp + '%  ·  ' : ''}
            {[info.x, info.y, info.z].join(', ')}
          </p>
        )}
      </section>
      <small {...p(s.tiny, s.sub)}>
        {raceNames[person.race] || person.race} · PvP {fmt(person.pvp)} · PK {fmt(person.pk)} · Адена{' '}
        {fmt(person.adena)}
      </small>
      <Button
        label="На мапі"
        icon={<MapPin size={16} />}
        onClick={() => map(person.name)}
        isDisabled={!!world && !info}
      />
      <IconButton label="Закрити картку" variant="ghost" icon={<X size={17} />} onClick={close} />
    </section>
  )
}
export type RosterView = 'rank' | 'bots' | 'clans'
type Props = {
  rank: Rank
  live: Map<string, Presence> | null
  view: RosterView
  start: Partial<Filters>
  map: (name: string) => void
  go: (page: RosterView, start?: Partial<Filters>) => void
  reload: () => void
  loading: boolean
}
export function Roster({ rank, live, view, start, map, go, reload, loading }: Props) {
  const clans = view === 'clans',
    bots = view === 'bots'
  const defaults = { ...empty, who: bots ? ('bots' as const) : ('all' as const) }
  const [f, set] = useState<Filters>({ ...defaults, ...start })
  const [filters, expand] = useState(Boolean(start.race || start.cls || start.clan || start.role || start.who))
  const [metric, setMetric] = useState<SortKey>('lvl')
  const [sort, sortBy] = useState<Sort>({ key: 'lvl', desc: true })
  const [page, showPage] = useState(0)
  const [selected, select] = useState('')
  const [fullTable, full] = useState(false)
  const sheet = useRef<HTMLElement>(null)
  const people = rank.people
  const rows = clans
    ? ordered(filterClans(rank.clans, f.query), sort)
    : ordered(filterPeople(people, f, live, metric), sort)
  const last = Math.max(0, Math.ceil(rows.length / perPage) - 1)
  const offset = Math.min(page, last) * perPage
  const chosen = people.find((r) => r.name === selected)
  const top = people.reduce((a, b) => Math.max(a, b.lvl), 0)
  const botsCount = people.filter((r) => !r.human).length
  const active = Object.keys(empty).some(
    (k) => k !== 'query' && f[k as keyof Filters] !== defaults[k as keyof Filters],
  )
  const update = (values: Partial<Filters>) => {
    set((prev) => ({ ...prev, ...values }))
    select('')
    showPage(0)
  }
  const changeSort = (next: Sort) => {
    sortBy(next)
    showPage(0)
    select('')
  }
  const jump = (key: SortKey) => {
    setMetric(key)
    changeSort({ key, desc: true })
  }
  useLayoutEffect(() => {
    sheet.current?.scrollTo(0, 0)
  }, [f, sort, offset])
  const columns = clans ? clanColumns : heroColumns
  const classes = Array.from(
    new Set(
      people.filter((r) => (!f.race || r.race === f.race) && (!f.role || r.role === f.role)).map((r) => r.cls),
    ),
  ).sort()
  const numeric = (key: SortKey) => !['name', 'cls', 'race', 'clan', 'leader'].includes(key)
  const responsive = (key: SortKey) => {
    if (fullTable || key === metric || key === sort.key) return false
    if (['pvp', 'pk'].includes(key)) return s.optional
    if (['race', 'rep', 'adena'].includes(key)) return s.secondary
    return false
  }
  const action = (r: Person | Clan) =>
    'cls' in r ? select(r.name === selected ? '' : r.name) : go('rank', { clan: r.name })
  const dataCell = (row: Person | Clan, key: SortKey) => {
    if (key === 'name')
      return (
        <button
          {...p(s.name)}
          title={'cls' in row ? 'Картка персонажа' : 'Показати учасників'}
          onClick={() => action(row)}
        >
          <Sigil row={row} live={live} />
          <VStack gap={0} hAlign="start">
            <strong {...p('human' in row && row.human && s.ice)}>{row.name}</strong>
            {'human' in row && (
              <small {...p(s.tiny, s.sub)}>
                {row.human
                  ? 'Гравець'
                  : bots
                    ? live?.has(row.name)
                      ? 'У грі'
                      : live
                        ? 'Поза грою'
                        : 'Бот'
                    : 'Бот'}
              </small>
            )}
          </VStack>
        </button>
      )
    if (key === 'race' && 'race' in row) return raceNames[row.race] || row.race
    if (key === 'cls' && 'cls' in row) return profession(row.cls)
    if (key === 'clan' && 'clan' in row)
      return row.clan ? (
        <button {...p(s.link)} onClick={() => go('clans', { query: row.clan })}>
          <Shield size={14} {...p(s.gold)} />
          {row.clan}
        </button>
      ) : (
        '—'
      )
    if (key === 'leader' && 'leader' in row) return row.leader || '—'
    const value = row[key as keyof typeof row]
    return typeof value === 'number' ? fmt(value) : value
  }
  return (
    <>
      <header {...p(s.hero)}>
        <figure {...p(s.art)}>
          <Skyline />
        </figure>
        <i {...p(s.shade)} />
        <h1 {...p(s.title)}>{clans ? 'Клани Адена' : bots ? 'Боти Адена' : 'Рейтинг героїв'}</h1>
        <section {...p(s.measures)} aria-label="Показники світу">
          {(
            [
              ['Найвищий рівень', top || '—', Crown, 'rank'],
              ['Персонажі', people.length, Users, 'rank'],
              ['Боти', botsCount, UserRound, 'bots'],
              ['Клани', rank.clans.length, Flag, 'clans'],
            ] as const
          ).map(([label, n, Icon, to]) => (
            <button key={label} {...p(s.metric)} onClick={() => go(to)}>
              <strong {...p(s.value)}>
                <Icon size={18} strokeWidth={1.7} {...p(s.gold, s.hideTiny)} />
                {n}
              </strong>
              {label}
            </button>
          ))}
        </section>
      </header>
      <section {...p(s.tools)}>
        <section {...p(s.row)}>
          {!clans && (
            <nav aria-label="Рейтинг за показником" {...p(s.tabs)}>
              {metrics.map(([id, label, Icon]) => (
                <button
                  key={id}
                  aria-pressed={metric === id}
                  {...p(s.tab, id === metric && s.active)}
                  onClick={() => jump(id)}
                >
                  <Icon size={16} {...p(s.hideTiny)} />
                  {label}
                </button>
              ))}
            </nav>
          )}
          <section {...p(s.fill)} />
          <section {...p(s.minSearch)}>
            <TextInput
              label="Пошук"
              placeholder={clans ? 'Клан або лідер' : 'Пошук'}
              isLabelHidden
              value={f.query}
              onChange={(query) => update({ query })}
              hasClear
              startIcon={<Search size={16} />}
              width="100%"
              controlXstyle={s.search}
            />
          </section>
          {!clans && (
            <button
              aria-expanded={filters}
              {...p(s.tab, (active || filters) && s.active)}
              onClick={() => expand(!filters)}
            >
              <SlidersHorizontal size={16} />
              Фільтри{active ? ' •' : ''}
            </button>
          )}
          {clans && <Button label="Усі клани" variant="ghost" onClick={() => update({ query: '' })} />}
        </section>
        {!clans && filters && (
          <section {...p(s.row)}>
            {!bots && (
              <select
                aria-label="Тип персонажа"
                {...p(s.select)}
                value={f.who}
                onChange={(e) => update({ who: e.target.value as Filters['who'] })}
              >
                <option value="all">Усі персонажі</option>
                <option value="live">Гравці</option>
                <option value="bots">Боти</option>
              </select>
            )}
            <Choose
              label="Усі раси"
              value={f.race}
              items={raceNames}
              change={(race) => update({ race, cls: '' })}
            />
            <Choose
              label="Усі ролі"
              value={f.role}
              items={roleNames}
              change={(role) => update({ role, cls: '' })}
            />
            <Choose
              label="Усі професії"
              value={f.cls}
              items={Object.fromEntries(classes.map((k) => [k, profession(k)]))}
              change={(cls) => update({ cls })}
            />
            <Choose
              label="Усі клани"
              value={f.clan}
              items={Object.fromEntries(rank.clans.map((c) => [c.name, c.name]))}
              change={(clan) => update({ clan })}
            />
            <button
              {...p(s.tab, f.online && s.active)}
              aria-pressed={f.online}
              onClick={() => update({ online: !f.online })}
            >
              <UserRoundCheck size={16} />У грі
            </button>
            <Button label="Скинути" size="sm" variant="ghost" onClick={() => update(defaults)} />
          </section>
        )}
      </section>
      <section ref={sheet} {...p(s.sheet)} tabIndex={0} aria-label="Результати">
        <table {...p(s.table)}>
          <thead>
            <tr>
              <th {...p(s.head, s.place)}>
                <button {...p(s.sort)} title="Початкове сортування" onClick={() => jump(metric)}>
                  №
                </button>
              </th>
              {columns.map((key) => (
                <th
                  scope="col"
                  key={key}
                  aria-sort={sort.key !== key ? 'none' : sort.desc ? 'descending' : 'ascending'}
                  {...p(
                    s.head,
                    responsive(key),
                    numeric(key) && s.right,
                    sort.key === key && s.gold,
                    key === 'adena' && s.last,
                  )}
                >
                  <button
                    {...p(s.sort)}
                    onClick={() => changeSort({ key, desc: sort.key === key ? !sort.desc : numeric(key) })}
                  >
                    {key === 'name' && clans ? 'Клан' : key === 'adena' && clans ? 'Скарбниця' : heads[key]}
                    {sort.key === key && (sort.desc ? <ArrowDown size={13} /> : <ArrowUp size={13} />)}
                  </button>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.slice(offset, offset + perPage).map((r, i) => (
              <tr key={r.name} {...p(s.tr, r.name === selected && s.active)}>
                <td {...p(s.cell, s.place)}>
                  {offset === 0 && i < 3 && sort.key === metric && sort.desc ? (
                    <b {...p(s.medallion, [s.gold, s.silver, s.bronze][i])}>{i + 1}</b>
                  ) : (
                    offset + i + 1
                  )}
                </td>
                {columns.map((key) => (
                  <td
                    key={key}
                    {...p(
                      s.cell,
                      responsive(key),
                      numeric(key) && s.right,
                      sort.key === key ? s.gold : key !== 'name' && s.sub,
                      key === 'adena' && s.last,
                    )}
                  >
                    {dataCell(r, key)}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
        {!rows.length && (
          <section {...p(s.center)}>
            <p>
              {f.online && !live
                ? 'Не вдалося отримати статус гравців.'
                : metric === 'pk' || metric === 'pvp'
                  ? 'За цим показником ще немає результатів.'
                  : 'Збігів немає.'}
            </p>
            <Button
              label="Скинути фільтри"
              onClick={() => {
                update(defaults)
                jump('lvl')
              }}
            />
          </section>
        )}
      </section>
      {chosen && <Detail person={chosen} world={live} close={() => select('')} map={map} />}
      <footer {...p(s.foot)}>
        <HStack gap={2} vAlign="center">
          <strong>
            {rows.length ? offset + 1 : 0}–{Math.min(rows.length, offset + perPage)} з {fmt(rows.length)}
          </strong>
          {last > 0 && (
            <>
              <IconButton
                size="sm"
                label="Попередня сторінка"
                icon={<ChevronLeft size={16} />}
                isDisabled={!offset}
                onClick={() => showPage(offset / perPage - 1)}
              />
              <IconButton
                size="sm"
                label="Наступна сторінка"
                icon={<ChevronRight size={16} />}
                isDisabled={offset / perPage >= last}
                onClick={() => showPage(offset / perPage + 1)}
              />
            </>
          )}
        </HStack>
        <button {...p(s.link, s.compact)} onClick={() => full(!fullTable)}>
          {fullTable ? 'Стисло' : 'Усі стовпці'}
        </button>
        <HStack gap={2} vAlign="center">
          <small {...p(s.tiny, s.hideTiny)}>
            Оновлено о{' '}
            {new Date(rank.updated).toLocaleTimeString('uk-UA', { hour: '2-digit', minute: '2-digit' })} · кожні{' '}
            {Math.round(rank.keep / 60000)} хв
          </small>
          <IconButton
            label="Оновити дані"
            tooltip="Перевірити оновлення"
            size="sm"
            variant="ghost"
            isDisabled={loading}
            icon={<RefreshCw size={14} />}
            onClick={reload}
          />
        </HStack>
      </footer>
    </>
  )
}
