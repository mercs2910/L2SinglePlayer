// Adapted from the Astryx dashboard template, copyright Meta Platforms, Inc. and affiliates.
import '@astryxdesign/core/reset.css'
import '@astryxdesign/core/astryx.css'
import { useEffect, useState } from 'react'
import * as stylex from '@stylexjs/stylex'
import { VStack, HStack, Layout, LayoutContent } from '@astryxdesign/core/Layout'
import { Text } from '@astryxdesign/core/Text'
import { Button } from '@astryxdesign/core/Button'
import { Grid } from '@astryxdesign/core/Grid'
import { TextInput } from '@astryxdesign/core/TextInput'
import { Theme } from '@astryxdesign/core/theme'
import {
  Swords,
  Sword,
  Skull,
  Flame,
  Eye,
  Music,
  Sparkles,
  Wind,
  Target,
  Sun,
  Crown,
  Zap,
  Shield,
  Check,
  Pin,
  X,
  RotateCcw,
  ArrowDownWideNarrow,
  WandSparkles,
  HeartPulse,
  Crosshair,
  BowArrow,
  type LucideIcon,
} from 'lucide-react'
import { themes } from '../astryx-themes.js'
import {
  db,
  initial,
  calculate,
  operations,
  meets,
  normalize,
  withBuff,
  preset,
  attrs,
  slots,
  suggest,
  type Effect,
  type Build,
} from '../engine.ts'
import { Sidebar, fmt, signed, ids } from '../controls.tsx'
import { s } from '../styles.ts'

const { effects, magic, classes, weapons, monsters, limits } = db
const examples: Record<string, Partial<Build>> = {
  Лучник: {},
  Дагер: { job: 108, weapon: 6590, position: 'back' },
  Титан: { job: 113, weapon: 6607, armor: 40, hp: 30 },
  Дуелянт: { job: 88, weapon: 6580, armor: 40, enchant: 4 },
  Тиран: { job: 114, weapon: 6602 },
  'Маг вогню': { job: 94, weapon: 6608, armor: 58, spell: 1230 },
  'Маг води': { job: 103, weapon: 6608, armor: 58, spell: 1235 },
  'Маг вітру': { job: 110, weapon: 6608, armor: 58, spell: 1239 },
  Некромант: { job: 95, weapon: 6608, armor: 58, spell: 1148 },
}
const physical = [
  1242, 1077, 1086, 1068, 1062, 1240, 1388, 1043, 274, 275, 271, 269, 272, 277, 1363, 4699,
]
const magical = [1059, 1085, 1303, 1062, 273, 276, 365, 349, 1355, 4703]
const names: Record<string, string> = {
  pAtk: 'Фіз. атака',
  mAtk: 'Маг. атака',
  critDmg: 'Сила кріта',
  critDmgPos: 'Сила кріта',
  critDmgAdd: 'До кріта',
  critRate: 'Шанс кріта',
  critRatePos: 'Шанс кріта',
  pAtkSpd: 'Швидкість атаки',
  mAtkSpd: 'Швидкість магії',
  accCombat: 'Точність',
  mCritRate: 'Маг. кріт',
  mReuse: 'Відкат магії',
  holyPower: 'Святість',
  mCritPower: 'Сила маг. кріта',
}
const icons: Record<number, LucideIcon> = {
  1242: Skull,
  1077: Crosshair,
  1086: Zap,
  1068: Sword,
  1062: Swords,
  1240: Eye,
  1388: Shield,
  1043: Sun,
  274: Flame,
  275: Wind,
  271: Swords,
  269: BowArrow,
  272: Target,
  1363: Crown,
  1356: Flame,
  1357: Wind,
  1059: WandSparkles,
  1303: Sparkles,
  4699: Crown,
  4700: Crown,
  312: Skull,
  176: HeartPulse,
}
const tabs = ['Усі', 'Бафи', 'Пісні й танці', 'Свої', 'Активні']
type Result = ReturnType<typeof calculate>
type State = { build: Build; pin: Build | null }
const storageKey = 'aden-dps-1'
function description(b: Build, id: number, rank: number) {
  const ops = operations(b, id, rank)
  return ops
    .map(({ stat, op, value }) => {
      const v =
        op === 'mul'
          ? signed(Math.round((value - 1) * 1000) / 10) + '%'
          : signed(op === 'sub' ? -value : value)
      return (names[stat] ?? stat) + ' ' + v
    })
    .join(' · ')
}

function Summary({ b, r, pin }: { b: Build; r: Result; pin: Build | null }) {
  const naked = calculate({ ...b, buffs: {} })
  const base = pin ? calculate(pin) : naked
  const delta = r.dps - base.dps
  const metrics = [
    ['Шанс кріта', fmt(r.crit * 100, 1) + '%', b.spell ? 'Магічний' : 'Рейтинг ' + r.a.critRate],
    ['Сила кріта', '×' + fmt(r.critical / Math.max(1, r.regular), 2), 'Кріт ' + fmt(r.critical)],
    [
      b.spell ? 'Успіх магії' : 'Влучність',
      fmt(r.hit * 100, 1) + '%',
      b.spell ? 'Повна шкода' : 'Точність ' + r.a.accCombat,
    ],
    ['Час атаки', fmt(r.cycle / 1000, 3) + ' с', fmt(1000 / r.cycle, 2) + ' атак/с'],
  ]
  return (
    <section {...stylex.props(s.metrics)} aria-label="Результат">
      <section {...stylex.props(s.stats)}>
        <VStack gap={1} xstyle={s.headline}>
          <strong {...stylex.props(s.brand)}>DPS</strong>
          <output data-testid="dps" {...stylex.props(s.dps)}>
            {fmt(r.dps, 1)}
          </output>
          <small {...stylex.props(s.tiny, delta > 0 ? s.up : delta < 0 ? s.down : s.muted)}>
            {base.dps > 0 ? signed((delta / base.dps) * 100) + '%' : signed(delta) + ' DPS'}{' '}
            {pin ? 'до бази' : 'від бафів'}
          </small>
        </VStack>
        {metrics.map(([label, value, note], index) => (
          <VStack key={label} gap={1} xstyle={[s.measure, index >= 2 && s.secondary]}>
            <small {...stylex.props(s.small)}>{label}</small>
            <strong {...stylex.props(s.value)}>{value}</strong>
            <small {...stylex.props(s.small)}>{note}</small>
          </VStack>
        ))}
      </section>
      <section {...stylex.props(s.strip)}>
        {[
          [b.spell ? 'M.Atk' : 'P.Atk', fmt(b.spell ? r.a.mAtk : r.a.pAtk)],
          [b.spell ? 'Casting Spd.' : 'Atk. Spd.', b.spell ? r.a.mAtkSpd : r.a.pAtkSpd],
          ['Без кріта', fmt(r.regular)],
          ['Середня шкода', fmt(r.average)],
          ['Без бафів', fmt(naked.dps, 1) + ' DPS'],
        ].map(([title, val]) => (
          <small key={title} {...stylex.props(s.tiny)}>
            <em {...stylex.props(s.muted)}>{title}</em>　{val}
          </small>
        ))}
      </section>
    </section>
  )
}

function emblem(e: Effect) {
  const stat = e.mods[0][0]
  const Icon =
    icons[e.id] ??
    (e.category === 'music'
      ? Music
      : stat.startsWith('m')
        ? Sparkles
        : stat.startsWith('crit')
          ? Crosshair
          : Sword)
  const color =
    e.id === 274 || e.id === 1356
      ? s.flame
      : e.id === 1242 || stat === 'critDmg'
        ? s.attack
        : stat.includes('Spd')
          ? s.speed
          : stat.startsWith('m') || stat === 'critRate'
            ? s.focus
            : stat === 'accCombat' || e.category === 'music'
              ? s.tune
              : s.gold
  return (
    <i {...stylex.props(s.icon, color)}>
      <Icon size={22} strokeWidth={1.7} />
    </i>
  )
}

function BuffList({ b, r, apply }: { b: Build; r: Result; apply: (build: Build) => void }) {
  const [tab, setTab] = useState(0),
    [query, search] = useState(''),
    [sort, order] = useState(false)
  const [count, setCount] = useState(5)
  const selected = ids(b.buffs)
  const space = slots(b, r.ranks)
  const self = ids(r.ranks).filter((id) => effects[id]?.category === 'self')
  const choices = [
    ...new Set([
      ...(b.spell ? magical : [1242, 274, 1077, 269, 1086, 275, 1068, 271, 1363, 1062, 1240, 1388]),
      ...self,
      ...db.support,
    ]),
  ]
  const searchable = (value: string) => value.toLowerCase().replaceAll('крі', 'кри').trim()
  const rows = choices.flatMap((id) => {
    const e = effects[id],
      on = !!b.buffs[id],
      max = r.ranks[id] ?? e.max,
      rank = b.buffs[id] ?? max
    if (![true, e.category === 'support', e.category === 'music', e.category === 'self', on][tab])
      return []
    const replaces = selected.find((i) => i !== id && effects[i].group === e.group)
    const full = !on && !replaces && !space.canAdd(e)
    const blocked = full || !meets(b, e.requires)
    const effect = description(b, id, rank)
    const reason = full
      ? 'Немає вільних місць'
      : e.requires.hp
        ? 'Потрібно ≤ ' + e.requires.hp + '% HP'
        : 'Потрібно ' + e.requires.kind?.split(',')[0]
    const info = blocked ? reason : effect || 'Не діє за цих умов'
    if (!searchable(e.name + ' ' + id + ' ' + info).includes(searchable(query))) return []
    const next = withBuff(b, id, on ? 0 : rank)
    const change = blocked ? 0 : (calculate(next).dps - r.dps) * (on ? -1 : 1)
    return [{ id, e, on, max, rank, info, blocked, replaces, next, change }]
  })
  if (sort) rows.sort((x, y) => y.change - x.change)

  function resetFilters() {
    setTab(0)
    search('')
  }
  return (
    <VStack gap={3}>
      <HStack wrap="wrap" gap={2} vAlign="center" hAlign="between">
        <HStack gap={2} vAlign="center">
          <Sparkles size={19} {...stylex.props(s.gold)} />
          <Text size="lg" weight="semibold">
            Бафи
          </Text>
          <Text type="supporting">
            {space.used}/{space.max} · пісні й танці {space.music}/{limits.MaxDanceAmount}
          </Text>
        </HStack>
        <HStack gap={2} wrap="wrap">
          <Button
            label={b.spell ? 'Набір мага' : 'Набір бійця'}
            size="sm"
            onClick={() => {
              apply(preset(b, b.spell ? magical : physical))
              resetFilters()
            }}
          />
          <Button
            label="Зняти всі"
            icon={<RotateCcw size={14} />}
            variant="ghost"
            size="sm"
            isDisabled={!selected.length}
            onClick={() => {
              apply({ ...b, buffs: {} })
              resetFilters()
            }}
          />
        </HStack>
      </HStack>
      <details>
        <summary {...stylex.props(s.more)}>
          <WandSparkles size={15} />
          Автопідбір за DPS
        </summary>
        <VStack gap={2} xstyle={s.inset}>
          <Text type="supporting">
            На кожному кроці додається баф із найбільшим приростом DPS за поточних умов. Уже вибрані
            залишаться. Доступні зовнішні бафи максимального рівня та власні вміння персонажа.
          </Text>
          <HStack gap={2} wrap="wrap" vAlign="center">
            <select
              aria-label="Скільки додати"
              {...stylex.props(s.examples)}
              value={count}
              onChange={(e) => setCount(+e.target.value)}
            >
              {[1, 3, 5, 10, 30].map((n) => (
                <option value={n} key={n}>
                  {n === 30 ? 'Усі корисні' : 'До ' + n}
                </option>
              ))}
            </select>
            <Button
              size="sm"
              label="Додати бафи"
              onClick={() => {
                apply(suggest(b, count))
                search('')
                setTab(4)
              }}
            />
          </HStack>
        </VStack>
      </details>
      {selected.length > 0 && (
        <HStack gap={1} wrap="wrap">
          {selected.map((id) => (
            <button
              key={id}
              aria-label={'Зняти ' + effects[id].name}
              {...stylex.props(s.chip)}
              onClick={() => apply(withBuff(b, id, 0))}
            >
              {effects[id].name} <X size={12} />
            </button>
          ))}
        </HStack>
      )}
      <HStack gap={2} wrap="wrap" vAlign="center">
        <section {...stylex.props(s.search)}>
          <TextInput
            type="search"
            startIcon="search"
            label="Пошук бафа"
            isLabelHidden
            hasClear
            value={query}
            placeholder="Назва, ефект або ID"
            onChange={search}
          />
        </section>
        <Button
          label="За DPS"
          icon={<ArrowDownWideNarrow size={16} />}
          variant={sort ? 'primary' : 'secondary'}
          onClick={() => order(!sort)}
        />
      </HStack>
      <HStack gap={1} wrap="wrap">
        {tabs.map((name, i) => (
          <Button
            key={name}
            label={name + (i === 4 ? ' · ' + selected.length : '')}
            size="sm"
            variant={tab === i ? 'primary' : 'ghost'}
            onClick={() => setTab(i)}
          />
        ))}
      </HStack>
      <Text type="supporting">
        Праворуч — приріст DPS від бафа. Якщо баф уже діє, показано його внесок у поточну збірку.
      </Text>
      {!b.spell && r.a.critRate >= limits.MaxPCritRate && (
        <Text size="sm" xstyle={s.gold}>
          Досягнуто межі рейтингу кріта ({limits.MaxPCritRate}). Бафи з нульовим внеском можна
          перевірити, знімаючи їх по одному.
        </Text>
      )}
      <Grid columns={{ minWidth: 304, max: 3 }} gap={2}>
        {rows.map(({ id, e, on, max, rank, info, blocked, replaces, next, change }) => (
          <article key={id} {...stylex.props(s.buff, on && s.selected, blocked && s.faint)}>
            <button
              {...stylex.props(s.toggle)}
              aria-label={e.name}
              aria-pressed={on}
              disabled={blocked}
              onClick={() => apply(next)}
            >
              {emblem(e)}
              <VStack gap={1}>
                <strong {...stylex.props(s.effectName)}>
                  {on && <Check size={15} {...stylex.props(s.check)} />} {e.name}
                </strong>
                <small {...stylex.props(s.small)}>{info}</small>
                {replaces && !blocked && (
                  <small {...stylex.props(s.gold)}>Замінить {effects[replaces].name}</small>
                )}
              </VStack>
            </button>
            <VStack gap={1} hAlign="end" xstyle={s.noShrink}>
              <strong
                {...stylex.props(s.change, change > 0.049 ? s.up : change < -0.049 ? s.down : s.muted)}
              >
                {blocked ? '—' : Math.abs(change) < 0.05 ? '0' : signed(change)}
              </strong>
              {max > 1 ? (
                <select
                  aria-label={'Рівень ' + e.name}
                  disabled={blocked}
                  value={rank}
                  onChange={(ev) => apply(withBuff(b, id, +ev.target.value))}
                  {...stylex.props(s.rank)}
                >
                  {Array.from({ length: max }, (_, i) => (
                    <option key={i} value={i + 1}>
                      Рів. {i + 1}
                    </option>
                  ))}
                </select>
              ) : null}
            </VStack>
          </article>
        ))}
      </Grid>
      {!rows.length && (
        <VStack gap={2} hAlign="start">
          <Text>За цим фільтром немає бафів.</Text>
          <Button label="Показати всі" size="sm" onClick={resetFilters} />
        </VStack>
      )}
    </VStack>
  )
}

function Breakdown({ b, r }: { b: Build; r: Result }) {
  return (
    <details {...stylex.props(s.details)}>
      <summary {...stylex.props(s.summary)}>Характеристики та формула DPS</summary>
      <VStack gap={2} xstyle={s.inset}>
        <Text>{attrs.map((k) => k + ' ' + r.base[k]).join(' · ')}</Text>
        <Text>
          P.Atk {fmt(r.a.pAtk, 1)} · M.Atk {fmt(r.a.mAtk, 1)} · Точність {r.a.accCombat}
        </Text>
        <Text>
          Влучність {fmt(r.hit * 100, 1)}% · Шанс кріта {fmt(r.crit * 100, 1)}% · Сила кріта ×
          {fmt(r.critical / Math.max(1, r.regular), 3)}
        </Text>
        <Text>
          Звичайна атака {fmt(r.regular, 1)} · Критична {fmt(r.critical, 1)} · Середня{' '}
          {fmt(r.average, 1)}
        </Text>
        {!b.spell && (
          <Text>
            Множник кріта ×{fmt(2 * r.a.critDmg * r.a.critDmgPos, 3)} · Додаткова сила кріта{' '}
            {fmt(r.a.critDmgAdd, 1)} до перерахунку за захистом.
          </Text>
        )}
        <Text>
          Атака {r.cast} мс · Перезаряджання {r.reuse} мс · Цикл {r.cycle} мс
        </Text>
        <Text weight="semibold">
          {fmt(r.average, 2)} ÷ {fmt(r.cycle / 1000, 3)} с = {fmt(r.dps, 1)} DPS
        </Text>
        <Text type="supporting">
          {b.spell
            ? 'Повтор одного заклинання. Враховано шанс часткової та повної невдачі. Відкат і підготовка відбуваються паралельно.'
            : 'Середня шкода враховує промахи, критичні удари та розкид зброї.'}{' '}
          {r.dual ? 'Для парної зброї показано суму двох ударів.' : ''}
        </Text>
        <Text type="supporting">
          За рівної висоти, без пауз на рух, відновлення MP чи повторне накладання бафів. Ціль — один
          звичайний монстр без щита, елітних бонусів і тимчасових ефектів. Додаткова шкода від
          спрацьовувань предметів не врахована.
        </Text>
        <Text weight="semibold">Пасивні бонуси та спорядження</Text>
        {ids(r.active)
          .filter((i) => !b.buffs[i] && description(b, i, r.active[i]))
          .map((i) => (
            <Text type="supporting" key={i}>
              {effects[i].name} · {r.active[i]} — {description(b, i, r.active[i])}
            </Text>
          ))}
      </VStack>
    </details>
  )
}

function Content() {
  const [state, setState] = useState<State>({ build: initial, pin: null })
  const [showProfile, show] = useState(false)
  const [ready, hydrate] = useState(false)
  const [storage, available] = useState(true)
  useEffect(() => {
    try {
      const saved = localStorage.getItem(storageKey)
      if (saved) {
        const parsed: State = JSON.parse(saved)
        const build = normalize(parsed.build),
          pin = parsed.pin && normalize(parsed.pin)
        if (Number.isFinite(calculate(build).dps) && (!pin || Number.isFinite(calculate(pin).dps)))
          setState({ build, pin })
      }
    } catch {
      available(false)
    }
    hydrate(true)
  }, [])
  useEffect(() => {
    if (ready)
      try {
        localStorage.setItem(storageKey, JSON.stringify(state))
      } catch {
        available(false)
      }
  }, [ready, state])
  const { build: b, pin } = state
  const r = calculate(b)
  const ref = pin && calculate(pin)
  function apply(build: Build) {
    setState({ ...state, build: normalize(build) })
  }
  function patch(change: Partial<Build>) {
    apply({ ...b, ...change })
  }
  return (
    <section {...stylex.props(s.root)}>
      <Layout
        height="auto"
        contentWidth={1380}
        content={
          <LayoutContent role="main" padding={6} isScrollable={false}>
            <VStack gap={4}>
              <HStack hAlign="between" vAlign="center" gap={3} wrap="wrap">
                <HStack gap={3} vAlign="center">
                  <Swords size={37} strokeWidth={1.35} {...stylex.props(s.gold)} />
                  <VStack gap={1}>
                    <strong {...stylex.props(s.brand)}>ECHOES OF ADEN · INTERLUDE</strong>
                    <h1 {...stylex.props(s.title)}>Калькулятор DPS</h1>
                  </VStack>
                </HStack>
                <HStack gap={2} wrap="wrap" vAlign="center">
                  <select
                    aria-label="Готовий персонаж"
                    value=""
                    {...stylex.props(s.examples)}
                    onChange={(e) =>
                      apply({
                        ...initial,
                        ...examples[e.target.value],
                        target: b.target,
                        custom: b.custom,
                      })
                    }
                  >
                    <option disabled value="">
                      Приклади
                    </option>
                    {Object.keys(examples).map((k) => (
                      <option key={k} value={k}>
                        {k}
                      </option>
                    ))}
                  </select>
                  <Button
                    size="sm"
                    label={pin ? 'Оновити базу' : 'Закріпити білд'}
                    icon={<Pin size={14} />}
                    onClick={() => setState({ ...state, pin: b })}
                  />
                </HStack>
              </HStack>
              <Summary b={b} r={r} pin={pin} />
              {pin && ref && (
                <HStack xstyle={s.pin} wrap="wrap" hAlign="between" gap={2} vAlign="center">
                  <VStack gap={1}>
                    <Text weight="semibold">
                      База · {classes[pin.job].name} {pin.level} · {fmt(ref.dps, 1)} DPS ·{' '}
                      {signed(r.dps - ref.dps)} DPS
                    </Text>
                    <Text type="supporting">
                      {weapons[pin.weapon].name} +{pin.enchant} · {magic[pin.spell]?.name ?? 'Автоатака'}{' '}
                      · {ids(pin.buffs).length} бафів · {monsters[pin.target]?.name ?? 'Власна ціль'}
                    </Text>
                    <Text type="supporting">
                      Шанс кріта {signed((r.crit - ref.crit) * 100)} в. п. · Шкода кріта{' '}
                      {signed(r.critical - ref.critical)} · Цикл {signed(r.cycle - ref.cycle)} мс
                    </Text>
                    {(pin.target !== b.target ||
                      (!pin.target && JSON.stringify(pin.custom) !== JSON.stringify(b.custom))) && (
                      <Text xstyle={s.gold}>Цілі відрізняються</Text>
                    )}
                  </VStack>
                  <HStack gap={1}>
                    <Button
                      size="sm"
                      label="Поміняти місцями"
                      onClick={() => setState({ build: pin, pin: b })}
                    />
                    <Button
                      label="Відкріпити"
                      size="sm"
                      variant="ghost"
                      onClick={() => setState({ ...state, pin: null })}
                    />
                  </HStack>
                </HStack>
              )}
              <section {...stylex.props(s.workspace)}>
                <VStack gap={2}>
                  <section {...stylex.props(s.mobileOnly)}>
                    <Button
                      width="100%"
                      label={
                        showProfile
                          ? 'Сховати налаштування'
                          : classes[b.job].name + ' · ' + b.level + ' · Налаштування'
                      }
                      onClick={() => show(!showProfile)}
                    />
                  </section>
                  <section {...stylex.props(!showProfile && s.hideMobile)}>
                    <VStack gap={3}>
                      <Sidebar b={b} patch={patch} penalty={r.penalty} />
                      <Breakdown b={b} r={r} />
                    </VStack>
                  </section>
                </VStack>
                <VStack gap={4}>
                  <BuffList key={b.job} b={b} r={r} apply={apply} />
                </VStack>
              </section>
              <Text type="supporting">
                Mobius Interlude · PvE ·{' '}
                {storage
                  ? 'Збірка зберігається в цьому браузері.'
                  : 'Сховище браузера недоступне. Збірка діє до закриття сторінки.'}
              </Text>
            </VStack>
          </LayoutContent>
        }
      />
    </section>
  )
}
export default function Dashboard() {
  return (
    <Theme theme={themes.gothic} mode="dark">
      <Content />
    </Theme>
  )
}
