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
import { SegmentedControl, SegmentedControlItem } from '@astryxdesign/core/SegmentedControl'
import { Swords, Sparkles, Check, Pin, RotateCcw, ArrowDownWideNarrow, WandSparkles } from 'lucide-react'
import { EffectSlots, SkillIcon, sideLabels, tabNames, type EffectTab, type Entry } from '../slots.tsx'
import { SupportFilter, SupportLevels, sourceLabel } from '../support-filter.tsx'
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
  orderedBuffs,
  withDebuff,
  supportPool,
  restoreSupporters,
  unavailableBuffs,
  fitSupport,
  type Supporter,
  type Side,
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
  pDef: 'Фіз. захист',
  mDef: 'Маг. захист',
  rEvas: 'Ухилення',
  regHp: 'Відновлення HP',
  regMp: 'Відновлення MP',
  maxHp: 'Макс. HP',
  maxMp: 'Макс. MP',
  maxCp: 'Макс. CP',
  hpPercent: 'Макс. HP',
  runSpd: 'Швидкість бігу',
  rShld: 'Шанс блоку',
  sDef: 'Захист щита',
  cancel: 'Переривання магії',
  reflectDam: 'Відбиття шкоди',
  absorbDam: 'Вампіризм',
  healEffect: 'Ефект лікування',
  cancelVuln: 'Вразливість до зняття бафів',
  debuffVuln: 'Вразливість до дебафів',
  magicalMpConsumeRate: 'Витрати MP на магію',
  physicalMpConsumeRate: 'Витрати MP на фіз. уміння',
  pReuse: 'Відкат фіз. умінь',
  damageZoneVuln: 'Шкода від зон',
  weightPenalty: 'Ліміт ваги',
  breath: 'Запас повітря',
  waterRes: 'Опір воді',
  fireRes: 'Опір вогню',
  windRes: 'Опір вітру',
  earthRes: 'Опір землі',
  holyRes: 'Опір святості',
  darkRes: 'Опір темряві',
  HOLD: 'Опір утриманню',
  SLEEP: 'Опір сну',
  DERANGEMENT: 'Опір ментальним ефектам',
  BLEED: 'Опір кровотечі',
  POISON: 'Опір отруєнню',
  SHOCK: 'Опір оглушенню',
}
const percentStats = new Set(['hpPercent', 'absorbDam', 'reflectDam'])
const tabs = Object.keys(tabNames) as EffectTab[]
type Result = ReturnType<typeof calculate>
type State = { build: Build; pin: Build | null; roster: Supporter[] }
const storageKey = 'aden-dps-1'
function description(b: Build, id: number, rank: number) {
  const ops = [
    ...operations(b, id, rank),
    ...operations(b, id, rank, 'defence'),
    ...operations(b, id, rank, 'details'),
  ]
  return ops
    .map(({ stat, op, value }) => {
      const v =
        op === 'mul'
          ? signed(Math.round((value - 1) * 1000) / 10) + '%'
          : signed(op === 'sub' ? -value : value) + (percentStats.has(stat) ? '%' : '')
      return (names[stat] ?? stat) + ' ' + v
    })
    .join(' · ')
}

function Summary({ b, r, pin }: { b: Build; r: Result; pin: Build | null }) {
  const unbuffed = calculate({ ...b, buffs: {}, buffOrder: [], debuffs: [] })
  const base = pin ? calculate(pin) : unbuffed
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
            {pin ? 'до бази' : 'від ефектів'}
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
          ['Без ефектів', fmt(unbuffed.dps, 1) + ' DPS'],
        ].map(([title, val]) => (
          <small key={title} {...stylex.props(s.tiny)}>
            <em {...stylex.props(s.muted)}>{title}</em>　{val}
          </small>
        ))}
      </section>
    </section>
  )
}

type BuffListProps = {
  b: Build
  r: Result
  apply: (build: Build) => void
  roster: Supporter[]
  setRoster: (roster: Supporter[]) => void
}
function BuffList({ b, r, apply, roster, setRoster }: BuffListProps) {
  const [tab, setTab] = useState<EffectTab>('all'),
    [query, search] = useState(''),
    [sort, order] = useState(false)
  const [count, setCount] = useState(5)
  const [side, setSide] = useState<Side>('target')
  const selected = orderedBuffs(b)
  const pool = supportPool(roster)
  const availableCount = pool ? Object.keys(pool).length : db.support.length
  const template = b.spell ? magical : physical
  const filteredKit = pool && preset(b, template, pool)
  const outside = unavailableBuffs(b, pool)
  function changeRoster(next: Supporter[]) {
    setRoster(next)
    if (tab !== 'support' && tab !== 'music') setTab('all')
  }
  const space = slots(b)
  const activeCount = selected.length + space.debuffs
  const self = ids(r.ranks).filter((id) => effects[id]?.category === 'self')
  const choices = [
    ...new Set([
      ...(b.spell ? magical : [1242, 274, 1077, 269, 1086, 275, 1068, 271, 1363, 1062, 1240, 1388]),
      ...self,
      ...db.support,
    ]),
  ]
  const searchable = (value: string) => value.toLowerCase().replaceAll('крі', 'кри').trim()
  const entries: Entry[] = choices
    .filter((id) => {
      if (tab === 'active') return b.buffs[id]
      if (tab === 'self') return effects[id].category === 'self'
      return (!pool || pool[id]) && (tab === 'all' || effects[id].category === tab)
    })
    .map((id) => ({ id }))
  const debuffEntries: Entry[] =
    tab === 'active'
      ? b.debuffs
      : (tab === 'all' && !pool) || tab === 'debuff'
        ? db.debuffs.map((id) => ({ id, side }))
        : []
  function rowsFor(items: Entry[]) {
    const rows = items.flatMap(({ id, side: who }) => {
      const e = effects[id]
      const active = who ? b.debuffs.find((d) => d.id === id && d.side === who)?.rank : b.buffs[id]
      const on = !!active
      const external = e.category === 'support' || e.category === 'music'
      const source = external && pool ? pool[id] : undefined
      const max = external && pool ? (source?.max ?? 0) : who ? e.max : (r.ranks[id] ?? e.max)
      const provider = source ? sourceLabel(source) : external && pool ? 'Поза складом' : ''
      const rank = active ?? max
      const label = e.name + (who ? ' ' + sideLabels[who].toLowerCase() : '')
      const groupDebuff = b.debuffs.find(
        (d) => d.side === (who ?? 'player') && effects[d.id].group === e.group,
      )
      const groupBuff = who !== 'target' && selected.find((i) => effects[i].group === e.group)
      const replaces = on ? undefined : groupDebuff?.id || groupBuff
      const full = who ? !groupDebuff && space.debuffs >= limits.MaxDebuffAmount : !space.canAdd(e)
      const blocked = full || !meets(b, e.requires)
      const effect = description(b, id, rank)
      const reason = full
        ? 'Немає вільних місць'
        : e.requires.hp
          ? 'Потрібно ≤ ' + e.requires.hp + '% HP'
          : 'Потрібно ' + e.requires.kind?.split(',')[0]
      const info = blocked ? reason : effect || 'Не діє за цих умов'
      if (!searchable(label + ' ' + id + ' ' + effect + ' ' + provider).includes(searchable(query)))
        return []
      const edit = (level: number) => (who ? withDebuff(b, id, level, who) : withBuff(b, id, level))
      const next = edit(on ? 0 : rank)
      const change =
        blocked || (!who && !e.mods.length && !replaces)
          ? 0
          : (calculate(next).dps - r.dps) * (on ? -1 : 1)
      return [
        { id, e, on, max, rank, info, blocked, replaces, next, change, edit, label, who, provider },
      ]
    })
    if (sort) rows.sort((x, y) => y.change - x.change)
    else if (items === debuffEntries && tab !== 'active') {
      // Put effects relevant to the selected actor and attack mode first.
      rows.sort((x, y) => Number(!!y.change) - Number(!!x.change))
    }
    return rows
  }
  const rows = rowsFor(entries),
    debuffRows = rowsFor(debuffEntries)
  function cards(list: typeof rows) {
    return (
      <Grid columns={{ minWidth: 304, max: 3 }} gap={2}>
        {list.map(
          ({
            id,
            e,
            on,
            max,
            rank,
            info,
            blocked,
            replaces,
            next,
            change,
            edit,
            label,
            who,
            provider,
          }) => (
            <article
              key={id + '-' + who}
              {...stylex.props(s.buff, on && s.selected, blocked && s.faint)}
            >
              <button
                {...stylex.props(s.toggle)}
                aria-label={label}
                aria-pressed={on}
                disabled={blocked}
                onClick={() => apply(next)}
              >
                <SkillIcon id={id} />
                <VStack gap={1}>
                  <strong {...stylex.props(s.effectName)}>
                    {on && <Check size={15} {...stylex.props(s.check)} />} {e.name}
                  </strong>
                  {provider && (
                    <small {...stylex.props(s.tiny, rank > max ? s.down : s.gold)}>
                      {provider}
                      {rank > max && ' · діє рів. ' + rank}
                    </small>
                  )}
                  {who && (
                    <small {...stylex.props(s.tiny, who === 'target' ? s.gold : s.down)}>
                      {sideLabels[who]}
                    </small>
                  )}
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
                {max > 1 || (max > 0 && rank > max) ? (
                  <select
                    aria-label={'Рівень ' + label}
                    disabled={blocked}
                    value={rank}
                    onChange={(ev) => apply(edit(+ev.target.value))}
                    {...stylex.props(s.rank)}
                  >
                    {rank > max && (
                      <option value={rank} disabled>
                        Рів. {rank}
                      </option>
                    )}
                    {Array.from({ length: max }, (_, i) => (
                      <option key={i} value={i + 1}>
                        Рів. {i + 1}
                      </option>
                    ))}
                  </select>
                ) : null}
              </VStack>
            </article>
          ),
        )}
      </Grid>
    )
  }
  function filter(tab: EffectTab) {
    setTab(tab)
    search('')
  }
  return (
    <VStack gap={3}>
      <HStack wrap="wrap" gap={2} vAlign="center" hAlign="between">
        <HStack gap={2} vAlign="center">
          <Sparkles size={19} {...stylex.props(s.gold)} />
          <Text size="lg" weight="semibold">
            Ефекти
          </Text>
        </HStack>
        <HStack gap={2} wrap="wrap">
          <Button
            label={b.spell ? 'Набір мага' : 'Набір бійця'}
            size="sm"
            isDisabled={filteredKit?.buffOrder.length === 0}
            onClick={() => {
              apply(filteredKit ?? preset(b, template))
              filter(pool ? 'active' : 'all')
            }}
          />
          <Button
            label="Зняти всі"
            icon={<RotateCcw size={14} />}
            variant="ghost"
            size="sm"
            isDisabled={!activeCount}
            onClick={() => {
              apply({ ...b, buffs: {}, buffOrder: [], debuffs: [] })
              filter('all')
            }}
          />
        </HStack>
      </HStack>
      <EffectSlots b={b} apply={apply} filter={filter} />
      <details>
        <summary {...stylex.props(s.more)}>
          <WandSparkles size={15} />
          Автопідбір за DPS
        </summary>
        <VStack gap={2} xstyle={s.inset}>
          <Text type="supporting">
            На кожному кроці додається баф із найбільшим приростом DPS за поточних умов. Уже вибрані
            залишаться.{' '}
            {pool
              ? 'Додаються лише бафи вибраних сапортів з урахуванням їхніх рівнів.'
              : 'Доступні зовнішні бафи максимального рівня та власні вміння персонажа.'}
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
              isDisabled={!availableCount}
              onClick={() => {
                apply(suggest(b, count, pool))
                filter('active')
              }}
            />
          </HStack>
        </VStack>
      </details>
      <HStack gap={2} wrap="wrap" vAlign="center">
        <section {...stylex.props(s.supportFilter)}>
          <SupportFilter roster={roster} onChange={changeRoster} />
        </section>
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
      {pool && <SupportLevels roster={roster} onChange={changeRoster} />}
      {pool && outside.length > 0 && (
        <HStack gap={2} wrap="wrap" vAlign="center" hAlign="between" xstyle={s.note}>
          <VStack gap={1} xstyle={s.search}>
            <Text size="sm" weight="semibold" xstyle={s.gold}>
              Група не може дати частину активних бафів на вибраному рівні
            </Text>
            <Text size="sm" type="supporting">
              {outside
                .map(
                  (id) =>
                    effects[id].name +
                    (pool[id] ? ' ' + b.buffs[id] + ' → ' + pool[id].max : ' — зняти'),
                )
                .join(' · ')}
            </Text>
          </VStack>
          <Button size="sm" label="Залишити доступні" onClick={() => apply(fitSupport(b, pool))} />
        </HStack>
      )}
      <HStack gap={1} wrap="wrap">
        {tabs.map((key) => (
          <Button
            key={key}
            label={
              key === 'all' && pool
                ? 'Доступні · ' + availableCount
                : tabNames[key] + (key === 'active' ? ' · ' + activeCount : '')
            }
            size="sm"
            variant={tab === key ? 'primary' : 'ghost'}
            onClick={() => setTab(key)}
          />
        ))}
      </HStack>
      <Text type="supporting">
        {pool && (tab === 'all' || tab === 'music' || tab === 'support')
          ? 'Під назвою видно, хто дає баф і якого рівня. Праворуч — зміна DPS.'
          : 'Праворуч показано зміну DPS після додавання ефекту. Для активних ефектів видно їхній внесок.'}
      </Text>
      {tab !== 'debuff' && !b.spell && r.a.critRate >= limits.MaxPCritRate && (
        <Text size="sm" xstyle={s.gold}>
          Досягнуто межі рейтингу кріта ({limits.MaxPCritRate}). Бафи з нульовим внеском можна
          перевірити, знімаючи їх по одному.
        </Text>
      )}
      {rows.length > 0 && cards(rows)}
      {(tab === 'debuff' || (tab === 'all' && debuffRows.length > 0)) && (
        <VStack gap={2}>
          <HStack vAlign="center" wrap="wrap" gap={3} hAlign="between">
            <Text weight="semibold">
              Дебафи · {space.debuffs}/{limits.MaxDebuffAmount}
            </Text>
            <SegmentedControl
              size="sm"
              label="Кому накласти дебаф"
              value={side}
              onChange={(v) => setSide(v as Side)}
            >
              <SegmentedControlItem value="target" label="На цілі" />
              <SegmentedControlItem value="player" label="На персонажі" />
            </SegmentedControl>
          </HStack>
          <Text type="supporting">
            Вибери сторону й натисни на дебаф. Обидві сторони ділять чотири місця. Рахуються вже
            накладені ефекти.
          </Text>
        </VStack>
      )}
      {debuffRows.length > 0 && cards(debuffRows)}
      {!rows.length && !debuffRows.length && (
        <VStack gap={2} hAlign="start">
          <Text>
            {!availableCount && (tab === 'all' || tab === 'music' || tab === 'support')
              ? 'На цьому рівні вибрані сапорти ще не мають бафів.'
              : pool && !query && tab === 'music'
                ? 'Для пісень обери Sword Singer, для танців — Bladedancer.'
                : 'За цим фільтром немає ефектів.'}
          </Text>
          <Button
            label={pool && availableCount ? 'Показати доступні' : 'Показати всі'}
            size="sm"
            onClick={() => {
              if (!availableCount) setRoster([])
              filter('all')
            }}
          />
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
          звичайний монстр без щита й елітних бонусів. Вибрані дебафи вважаються накладеними на весь час
          бою. Враховано їхній вплив на характеристики, без разової шкоди, зупинок через контроль і
          випадкових спрацьовувань предметів.
        </Text>
        {b.debuffs.some((d) => d.side === 'target') && (
          <Text>
            Ціль після дебафів · P.Def {fmt(r.target.pDef, 1)} · M.Def {fmt(r.target.mDef, 1)} · Ухилення{' '}
            {r.target.rEvas}
          </Text>
        )}
        <Text weight="semibold">Пасивні бонуси та спорядження</Text>
        {ids(r.active)
          .filter((i) => effects[i].category === 'passive' && description(b, i, r.active[i]))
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
  const [state, setState] = useState<State>({ build: initial, pin: null, roster: [] })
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
          setState({ build, pin, roster: restoreSupporters(parsed.roster) })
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
                      · {ids(pin.buffs).length} бафів · {pin.debuffs.length} дебафів ·{' '}
                      {monsters[pin.target]?.name ?? 'Власна ціль'}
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
                      onClick={() => setState({ ...state, build: pin, pin: b })}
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
                      <Sidebar b={b} patch={patch} penalty={r.penalty} effective={r.target} />
                      <Breakdown b={b} r={r} />
                    </VStack>
                  </section>
                </VStack>
                <VStack gap={4}>
                  <BuffList
                    key={b.job}
                    b={b}
                    r={r}
                    apply={apply}
                    roster={state.roster}
                    setRoster={(roster) => setState({ ...state, roster })}
                  />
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
