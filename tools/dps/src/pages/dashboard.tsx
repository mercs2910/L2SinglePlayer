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
import { SetLibrary } from '../set-library.tsx'
import { AdvisorWindow } from '../advisor-window.tsx'
import { PartyInstructions } from '../advisor-results.tsx'
import { readBuildLink, toCode } from '../advisor-request.ts'
import { planFor } from '../advisor-report.ts'
import { LevelControls } from '../level-controls.tsx'
import { previewLevels, type LevelPreview } from '../level-preview.ts'
import { equipmentAtLevel, sameEquipment } from '../equipment.ts'
import {
  ChatHeader,
  chatState,
  currentLevels,
  linkPrefix,
  readChatBuild,
  type ChatBuild,
  type CalculatorState as State,
} from '../chat-build.tsx'
import { themes } from '../astryx-themes.js'
import {
  db,
  initial,
  calculate,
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
  supportChanges,
  legacySkills,
  fitSupport,
  overlaps,
  buffBlocker,
  ownPartySkills,
  targetDebuffs,
  averageDps,
  tankCycle,
  tankSkills,
  type Supporter,
  type Side,
  type Build,
  attackName,
  casts,
  servitorOf,
  usable,
} from '../engine.ts'
import { Sidebar, ids } from '../controls.tsx'
import { fmt, signed, description, effectNote, memberText, skillLabel } from '../format.ts'
import { s } from '../styles.ts'
import { GameBar, useGameParty, type GameSession } from '../game-sync.tsx'
import { partyGear } from '../game-party.ts'

const { effects, weapons, monsters, limits } = db
const examples: Record<string, Partial<Build>> = {
  Лучник: {},
  Дагер: { job: 108, weapon: 6590, position: 'back' },
  Титан: { job: 113, weapon: 6607, armor: 40, hp: 30 },
  Дуелянт: { job: 88, weapon: 6580, armor: 40, enchant: 4 },
  Тиран: { job: 114, weapon: 6602 },
  Спойлер: { job: 117, weapon: 6590, armor: 57, position: 'back' },
  Коваль: { job: 118, weapon: 6365, armor: 56 },
  'Маг вогню': { job: 94, weapon: 6608, armor: 58, spell: 1230 },
  'Маг води': { job: 103, weapon: 6608, armor: 58, spell: 1235 },
  'Маг вітру': { job: 110, weapon: 6608, armor: 58, spell: 1239 },
  Некромант: { job: 95, weapon: 6608, armor: 58, spell: 1148 },
  Сумонер: { job: 96, weapon: 6608, armor: 58, spell: 1276 },
}
const physical = [11004, 11033, 11003, 11034, 11001, 11031, 1363, 1062, 1240, 1388, 1043, 11036, 4699]
const magical = [11002, 1085, 1303, 1062, 11031, 11034, 11043, 11041, 1355, 4703]
const tabs = Object.keys(tabNames) as EffectTab[]
type Result = ReturnType<typeof calculate>
const storageKey = 'aden-dps-1'
function Summary({ b, r, pin }: { b: Build; r: Result; pin: Build | null }) {
  const unbuffed = calculate({ ...b, buffs: {}, buffOrder: [], debuffs: [] })
  const cycle = tankCycle(b, r.dps)
  const base = pin ? calculate(pin) : unbuffed
  const delta = r.dps - base.dps
  const metrics = [
    ['Шанс кріта', fmt(r.crit * 100, 1) + '%', casts(b) ? 'Магічний' : 'Рейтинг ' + r.a.critRate],
    ['Сила кріта', '×' + fmt(r.critical / Math.max(1, r.regular), 2), 'Кріт ' + fmt(r.critical)],
    [
      casts(b) ? 'Успіх магії' : 'Влучність',
      fmt(r.hit * 100, 1) + '%',
      casts(b) ? 'Повна шкода' : 'Точність ' + r.a.accCombat,
    ],
    ['Час атаки', fmt(r.cycle / 1000, 3) + ' с', fmt(1000 / r.cycle, 2) + ' атак/с'],
  ]
  return (
    <section {...stylex.props(s.metrics)} aria-label="Результат">
      <section {...stylex.props(s.stats)}>
        <VStack gap={1} xstyle={s.headline}>
          <strong {...stylex.props(s.brand)}>
            {b.buffs[11061] ? 'DPS · орел' : cycle ? 'DPS під бафом' : 'DPS'}
          </strong>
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
          [casts(b) ? 'M.Atk' : 'P.Atk', fmt(casts(b) ? r.a.mAtk : r.a.pAtk)],
          [casts(b) ? 'Casting Spd.' : 'Atk. Spd.', casts(b) ? r.a.mAtkSpd : r.a.pAtkSpd],
          ['Без кріта', fmt(r.regular)],
          ['Середня шкода', fmt(r.average)],
          ['Без ефектів', fmt(unbuffed.dps, 1) + ' DPS'],
        ].map(([title, val]) => (
          <small key={title} {...stylex.props(s.tiny)}>
            <em {...stylex.props(s.muted)}>{title}</em>　{val}
          </small>
        ))}
      </section>
      {cycle && (
        <section
          aria-label={
            cycle.windows.length === 1 && effects[cycle.id].tank
              ? 'DPS з відкатом танка'
              : 'Середній DPS'
          }
          {...stylex.props(s.strip, s.cycle)}
        >
          <Text size="sm" xstyle={s.gold}>
            {cycle.summary}
          </Text>
          <Text size="sm" type="supporting" xstyle={s.secondary}>
            {cycle.windows.length > 1
              ? 'Без цих підсилень'
              : cycle.id === 11061
                ? 'Решка'
                : 'Без цього бафа'}{' '}
            {fmt(cycle.baseline, 1)} DPS
          </Text>
          <Text size="sm" weight="semibold">
            У середньому {fmt(cycle.average, 1)} DPS
          </Text>
        </section>
      )}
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
  const pool = supportPool(roster, b)
  const average = tankCycle(b, r.dps)?.average ?? r.dps
  const ownParty = ownPartySkills(b)
  const debuffSources = targetDebuffs([...roster, b])
  // Collapse identical single/mass effects in the main list. Show all real
  // casts on the party tab, in search, and when inspecting the active set.
  function listed(id: number) {
    const base = effects[id].massOf
    if (base) return !!b.buffs[id] || !!(pool && !pool[base])
    return !selected.some((other) => effects[other].massOf === id && (!pool || pool[other]))
  }
  const availableCount = (pool ? ids(pool) : db.support).filter(listed).length
  const template = casts(b) ? magical : physical
  const filteredKit = pool && preset(b, [...template, ...tankSkills], pool)
  const changes = supportChanges(b, pool)
  function changeRoster(next: Supporter[]) {
    setRoster(next)
    if (tab === 'debuff' && next.length) return
    if (!['support', 'music', 'party', 'tanks'].includes(tab)) setTab('all')
  }
  const space = slots(b)
  const activeCount = selected.length + space.debuffs
  const self = ids(r.ranks).filter((id) => effects[id]?.category === 'self')
  const choices = [...new Set([...template, ...self, ...db.support])]
  const searchable = (value: string) => value.toLowerCase().replaceAll('крі', 'кри').trim()
  const entries: Entry[] = choices
    .filter((id) => {
      if (tab === 'active') return b.buffs[id]
      if (tab === 'self') return effects[id].category === 'self' || ownParty[id]
      if (pool && !pool[id]) return false
      if (tab === 'party') return effects[id].party
      if (tab === 'tanks') return effects[id].knight
      return (tab === 'all' || effects[id].category === tab) && (query.trim() || listed(id))
    })
    .map((id) => ({ id }))
  const showDebuffs = tab === 'debuff' || (tab === 'all' && !pool)
  const debuffEntries: Entry[] = []
  if (tab === 'active') debuffEntries.push(...b.debuffs)
  else if (showDebuffs) {
    for (const id of db.debuffs) debuffEntries.push({ id, side })
  } else if (tab === 'tanks' || tab === 'all' || tab === 'self') {
    for (const id of tankSkills) {
      if (effects[id].category !== 'debuff') continue
      if (tab === 'self' ? !!ownParty[id] : !pool || pool[id]) debuffEntries.push({ id, side: 'target' })
    }
  }
  function rowsFor(items: Entry[]) {
    const rows = items.flatMap(({ id, side: who }) => {
      const e = effects[id]
      const active = who ? b.debuffs.find((d) => d.id === id && d.side === who)?.rank : b.buffs[id]
      const on = !!active
      const external =
        e.category === 'support' || e.category === 'music' || (who === 'target' && e.tank && pool?.[id])
      const source = who === 'target' ? debuffSources[id] : external && pool ? pool[id] : undefined
      const own = tab === 'self' && ownParty[id]
      const max = own || source?.max || (external && pool ? 0 : who ? e.max : (r.ranks[id] ?? e.max))
      const provider = own
        ? 'Власне вміння · рів. ' + own
        : source
          ? sourceLabel(source, roster)
          : (external || who === 'target') && pool
            ? 'Поза складом'
            : ''
      const rank = active ?? max
      const label = skillLabel(id) + (who ? ' ' + sideLabels[who].toLowerCase() : '')
      const groupDebuff = b.debuffs.find((d) => d.side === (who ?? 'player') && overlaps(d.id, id))
      const groupBuffs = who === 'target' ? [] : selected.filter((i) => overlaps(i, id))
      const replaces = on ? [] : groupDebuff ? [groupDebuff.id] : groupBuffs
      const blocker = !who && !on && buffBlocker(b, id, rank)
      const full = who ? !groupDebuff && space.debuffs >= limits.MaxDebuffAmount : !space.canAdd(e)
      const blocked = !!blocker || full || !usable(b, id)
      const effect = description(b, id, rank, who)
      const reason = blocker
        ? 'Спочатку зніми ' + effects[blocker].name
        : full
          ? 'Немає вільних місць'
          : e.category === 'self' && !!e.servitor !== !!servitorOf(b)
            ? e.servitor
              ? 'Лише для слуги'
              : 'Не діє на слугу'
            : e.requires.hp
              ? 'Потрібно ≤ ' + e.requires.hp + '% HP'
              : e.requires.kind === 'SHIELD'
                ? 'Потрібен щит у лівій руці'
                : 'Потрібно ' + e.requires.kind?.split(',')[0]
      const info = blocked ? reason : effect || 'Не діє за цих умов'
      const note = effectNote(id, rank)
      if (query.trim()) {
        const aliases = e.pair?.replaces.map((old) => old + ' ' + (effects[old]?.name ?? '')).join(' ')
        if (
          !searchable([label, id, effect, provider, note, aliases].join(' ')).includes(searchable(query))
        )
          return []
      }
      const edit = (level: number) => (who ? withDebuff(b, id, level, who) : withBuff(b, id, level))
      const next = edit(on ? 0 : rank)
      const change =
        blocked || (!who && !e.mods.length && !replaces.length)
          ? 0
          : (averageDps(next) - average) * (on ? -1 : 1)
      return [
        {
          id,
          e,
          on,
          max,
          rank,
          info,
          note,
          blocked,
          replaces,
          next,
          change,
          edit,
          label,
          who,
          provider,
        },
      ]
    })
    if (sort) rows.sort((x, y) => y.change - x.change)
    else if (items === debuffEntries && tab !== 'active') {
      // Put effects relevant to the selected actor and attack mode first.
      rows.sort((x, y) => Number(!!y.change) - Number(!!x.change))
    }
    return rows
  }
  const split = !pool && tab !== 'active'
  const visible = tab === 'tanks' ? [...entries, ...debuffEntries] : entries
  const rows = rowsFor(split ? visible.filter(({ id }) => !legacySkills.has(id)) : visible)
  const legacy = split ? rowsFor(visible.filter(({ id }) => legacySkills.has(id))) : []
  const debuffRows = tab === 'tanks' ? [] : rowsFor(debuffEntries)
  function cards(list: typeof rows) {
    return (
      <Grid columns={{ minWidth: 304, max: tab === 'tanks' ? 2 : 3 }} gap={2}>
        {list.map(
          ({
            id,
            e,
            on,
            max,
            rank,
            info,
            note,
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
                title={(e.tank ?? e.pair)?.tooltip[rank - 1]}
                aria-pressed={on}
                disabled={blocked}
                onClick={() => apply(next)}
              >
                <SkillIcon id={id} />
                <VStack gap={1}>
                  <strong {...stylex.props(s.effectName)}>
                    {on && <Check size={15} {...stylex.props(s.check)} />} {skillLabel(id)}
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
                  {note && !blocked && <small {...stylex.props(s.tiny, s.muted)}>{note}</small>}
                  {replaces.length > 0 && !blocked && (
                    <small {...stylex.props(s.gold)}>
                      Замінить {replaces.map((old) => effects[old].name).join(' + ')}
                    </small>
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
                      <option
                        key={i}
                        value={i + 1}
                        disabled={!on && !!e.pair && !!replaces.length && !!buffBlocker(b, id, i + 1)}
                      >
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
            label={casts(b) ? 'Набір мага' : 'Набір бійця'}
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
            залишаться. Короткі підсилення оцінюються за середнім DPS з урахуванням відкату.{' '}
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
              isDisabled={
                !availableCount ||
                (pool !== null && !db.support.some((id) => pool[id]?.max && effects[id].mods.length))
              }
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
      {changes.size > 0 && (
        <HStack gap={2} wrap="wrap" vAlign="center" hAlign="between" xstyle={s.note}>
          <VStack gap={1} xstyle={s.search}>
            <Text size="sm" weight="semibold" xstyle={s.gold}>
              {pool
                ? 'Група не може дати частину активних бафів на вибраному рівні'
                : 'Для цих умінь є нові версії. Заміни стосуються лише відкритого білда.'}
            </Text>
            <Text size="sm" type="supporting">
              {[...changes]
                .map(([id, next]) => {
                  if (!next) return effects[id].name + ' — зняти'
                  if (next.id === id) return effects[id].name + ' ' + b.buffs[id] + ' → ' + next.rank
                  return effects[id].name + ' → ' + effects[next.id].name + ' ' + next.rank
                })
                .join(' · ')}
            </Text>
          </VStack>
          <Button
            size="sm"
            label={pool ? 'Залишити доступні' : 'Оновити бафи'}
            onClick={() => apply(fitSupport(b, pool))}
          />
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
        {tab === 'tanks'
          ? 'Combat Aura діє разом з одним із трьох коротких підсилень танка. Після вступу в групу зачекай 30 с. Insane Crusher діє на ворогів окремо.'
          : tab === 'party'
            ? 'Спільні ефекти для всієї групи. Підсилення коваля, Combat Aura та короткі вміння бардів не займають слотів.'
            : tab === 'music'
              ? 'Обидва барди знають спільні ритми. Кожен ритм займає одне місце й замінює відповідні пісні та танці. Dance of Berserker і Song of Purification є в «Групові» й діють без слота.'
              : pool && (tab === 'all' || tab === 'support')
                ? 'Під назвою видно, хто дає баф і якого рівня. Праворуч показано зміну середнього DPS.'
                : 'Праворуч показано зміну середнього DPS після додавання ефекту. Для активних ефектів видно їхній внесок.'}
      </Text>
      {tab !== 'debuff' && !casts(b) && r.a.critRate >= limits.MaxPCritRate && (
        <Text size="sm" xstyle={s.gold}>
          Досягнуто межі рейтингу кріта ({limits.MaxPCritRate}). Бафи з нульовим внеском можна
          перевірити, знімаючи їх по одному.
        </Text>
      )}
      {rows.length > 0 && cards(rows)}
      {legacy.length > 0 && (
        <VStack gap={2}>
          <Text weight="semibold">Попередні вміння</Text>
          <Text size="sm" type="supporting">
            На високих рівнях їх замінюють комбіновані бафи й ритми. Тут можна порівняти їх зі старими
            наборами.
          </Text>
          {cards(legacy)}
        </VStack>
      )}
      {showDebuffs && (tab === 'debuff' || debuffRows.length > 0) && (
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
      {!rows.length && !legacy.length && !debuffRows.length && (
        <VStack gap={2} hAlign="start">
          <Text>
            {pool && !query && tab === 'tanks'
              ? 'Обери Paladin, Temple Knight, Shillien Knight або Dark Avenger від 40-го рівня.'
              : !availableCount && (tab === 'all' || tab === 'music' || tab === 'support')
                ? 'На цьому рівні вибрані сапорти ще не мають бафів.'
                : pool && !query && tab === 'music'
                  ? 'Для ритмів обери Sword Singer або Bladedancer від 40-го рівня.'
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
        {!casts(b) && (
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
          {casts(b)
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

function Content({ game }: { game: GameSession }) {
  const [manual, setManual] = useState<State>({ build: initial, pin: null, roster: [] })
  const state = game.state ?? manual
  const setState = game.state ? game.change : setManual
  const [chat, setChat] = useState<ChatBuild | null>(null)
  const [linkedFile, setLinkedFile] = useState<ChatBuild | null>(null)
  const [levelError, setLevelError] = useState('')
  const [manualSource, setManualSource] = useState<Build>()
  const [partyOpen, openParty] = useState(false)
  const [trial, setTrial] = useState<{
    preview: LevelPreview
    chat: ChatBuild | null
    state: State
  } | null>(null)
  const [brokenLink, flagLink] = useState(false)
  const [opening, wait] = useState(false)
  const [showProfile, show] = useState(false)
  const [ready, hydrate] = useState(false)
  const [storage, available] = useState(true)
  useEffect(() => {
    const reopen = () => {
      if (window.location.hash.startsWith(linkPrefix)) window.location.reload()
    }
    window.addEventListener('hashchange', reopen)
    return () => window.removeEventListener('hashchange', reopen)
  }, [])
  useEffect(() => {
    if (game.state) {
      hydrate(true)
      return
    }
    const { hash } = window.location
    if (hash.startsWith(linkPrefix)) {
      wait(true)
      // Let the notice paint before a search that can take a second or two.
      const timer = window.setTimeout(() => {
        try {
          const link = readChatBuild(hash)
          setLinkedFile(link)
          setState(chatState(link))
          setChat(link)
        } catch {
          flagLink(true)
        }
        wait(false)
        hydrate(true)
      }, 50)
      return () => window.clearTimeout(timer)
    }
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
    if (ready && (!game.enabled || game.manual) && !linkedFile && !brokenLink)
      try {
        localStorage.setItem(storageKey, JSON.stringify(state))
      } catch {
        available(false)
      }
  }, [ready, state, game.enabled, game.manual, linkedFile, brokenLink])
  function changeLevels(preview: LevelPreview | null) {
    setLevelError('')
    if (!preview) {
      if (trial) {
        setChat(trial.chat)
        setState(trial.state)
        setTrial(null)
      }
      return
    }
    const { request, report } = preview
    const next: ChatBuild = {
      request,
      report,
      index: chat?.index ?? 0,
      variant: 0,
      drafts: {},
      origin: 'levels',
      equipment: preview.source.equipment,
    }
    setTrial({ preview, chat: trial ? trial.chat : chat, state: trial?.state ?? state })
    setChat(next)
    setState({ ...chatState(next), pin: state.pin })
  }
  function replace(next: State, plan: ChatBuild | null = null, manual?: Build) {
    setLevelError('')
    setTrial(null)
    setManualSource(manual)
    setChat(plan)
    setState(next)
  }
  function selectChat(variant: number, index: number, restore = false) {
    const active = chat ?? linkedFile
    if (!active) return
    const drafts = chat ? { ...chat.drafts, [chat.variant + '-' + chat.index]: state } : {}
    const next = { ...active, variant, index, drafts }
    setChat(next)
    setState((!restore && drafts[variant + '-' + index]) || chatState(next))
  }
  function openBuild(text: string) {
    const request = readBuildLink(text)
    const link: ChatBuild = {
      request,
      report: planFor(initial, [], request),
      variant: 0,
      index: 0,
      drafts: {},
    }
    const next = chatState(link)
    setLinkedFile(link)
    flagLink(false)
    replace(next, link)
    try {
      window.history.replaceState(null, '', '#build=' + encodeURIComponent(toCode(request)))
    } catch {
      // A local HTML file can still display the build without history access.
    }
  }
  const { build: b, pin } = state
  const group =
    game.state && game.party && game.seat && !chat
      ? partyGear(game.party, game.seat.player.id, b)
      : undefined
  const current = currentLevels(chat, group ? { ...state, roster: [] } : state, manualSource)
  const r = calculate(b)
  const ref = pin && calculate(pin)
  function apply(build: Build) {
    const sameJob = build.job === b.job
    let source = sameJob && sameEquipment(b, build) ? manualSource : undefined
    // A trip below a skill's unlock level is temporary. A deliberate edit
    // of the spell or buff list instead becomes the new choice for this hero.
    if (source && build.spell !== b.spell) source = { ...source, spell: build.spell }
    if (source && (build.buffs !== b.buffs || build.buffOrder !== b.buffOrder))
      source = { ...source, buffs: build.buffs, buffOrder: build.buffOrder }
    replace({ ...state, build: normalize(build) }, sameJob ? chat : null, source)
  }
  function patch(change: Partial<Build>) {
    if (change.level !== undefined && change.level !== b.level) {
      if (chat) updateMember(chat.index, change.level)
      else {
        // A standalone character can change level without a buff plan.
        const source = manualSource ?? b
        setManualSource(source)
        setState({
          ...state,
          build: normalize({
            ...b,
            spell: source.spell,
            buffs: source.buffs,
            buffOrder: source.buffOrder,
            ...change,
            ...equipmentAtLevel(source, change.level),
          }),
        })
      }
      return
    }
    apply({ ...b, ...change, ...(change.armor !== undefined && { partialArmor: undefined }) })
  }
  function updateMember(index: number, level: number) {
    const levels = current.players.map((m, i) => (i === index ? level : m.level))
    try {
      changeLevels(
        previewLevels(
          trial?.preview.source ?? current,
          levels,
          current.builds,
          trial?.preview.autoGear,
          current.players,
        ),
      )
    } catch (e) {
      setLevelError((e as Error).message)
    }
  }
  function changeRoster(roster: Supporter[]) {
    // Manual filters stay non-destructive until a build has actually been
    // chosen. A level edit on a calculated lineup reruns that same lineup.
    if (
      chat &&
      roster.length === state.roster.length &&
      roster.every((m, i) => m.job === state.roster[i].job)
    ) {
      const n = roster.findIndex((m, i) => m.level !== state.roster[i].level)
      if (n >= 0) {
        const index = current.players.findIndex(
          (m, i) =>
            (chat.report.party || i > 0) && m.job === roster[n].job && m.level === state.roster[n].level,
        )
        if (index >= 0) {
          updateMember(index, roster[n].level)
          return
        }
      }
    }
    replace({ ...state, roster }, null, current.equipment[chat?.index ?? 0])
  }
  if (game.enabled && !game.manual && !game.state)
    return (
      <section {...stylex.props(s.root, s.details)}>
        <GameBar game={game} />
      </section>
    )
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
                  {ready && (
                    <AdvisorWindow
                      b={b}
                      roster={state.roster}
                      group={group}
                      partyOpen={partyOpen}
                      closeParty={() => openParty(false)}
                      chat={chat ?? linkedFile}
                      selectChat={(v, i) => selectChat(v, i, true)}
                      apply={(plan, preview) => {
                        replace({ ...chatState(plan), pin: pin ?? b }, plan)
                        if (preview) setTrial({ preview, chat, state })
                      }}
                    />
                  )}
                  <SetLibrary
                    build={b}
                    roster={state.roster}
                    load={({ build, roster }) => replace({ build, roster, pin })}
                  />
                </HStack>
              </HStack>
              <GameBar game={game} />
              {opening && <Text>Рахую білд із посилання…</Text>}
              {brokenLink && (
                <Text xstyle={s.down}>
                  Не вдалося прочитати білд із чату. Відкрито початковий приклад. Збережені набори не
                  змінено.
                </Text>
              )}
              {chat && (linkedFile || chat.report.party) && (
                <ChatHeader chat={chat} builds={current.builds} select={selectChat} />
              )}
              {ready && (
                <LevelControls
                  key={current.players.map((m) => m.job).join('-')}
                  current={current}
                  index={chat?.index ?? 0}
                  preview={trial?.preview}
                  change={changeLevels}
                  manual={
                    chat
                      ? undefined
                      : {
                          initialLevel: manualSource?.level,
                          openLink: openBuild,
                          setLevel: (level) => patch({ level }),
                          party: () => openParty(true),
                        }
                  }
                />
              )}
              {chat?.report.party && <PartyInstructions plan={chat.report.variants[chat.variant]} />}
              {levelError && (
                <Text size="sm" xstyle={s.down}>
                  {levelError}
                </Text>
              )}
              <Summary b={b} r={r} pin={pin} />
              {pin && ref && (
                <HStack xstyle={s.pin} wrap="wrap" hAlign="between" gap={2} vAlign="center">
                  <VStack gap={1}>
                    <Text weight="semibold">
                      База · {memberText(pin)} · {fmt(ref.dps, 1)} DPS · {signed(r.dps - ref.dps)} DPS
                    </Text>
                    <Text type="supporting">
                      {weapons[pin.weapon].name} +{pin.enchant} · {attackName(pin)} ·{' '}
                      {ids(pin.buffs).length} бафів · {pin.debuffs.length} дебафів ·{' '}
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
                      onClick={() => replace({ ...state, build: pin, pin: b })}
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
                      label={showProfile ? 'Сховати налаштування' : memberText(b) + ' · Налаштування'}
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
                  {/* Wait for stored effects before rendering hundreds of cards and inline icons. */}
                  {ready && (
                    <BuffList
                      key={b.job}
                      b={b}
                      r={r}
                      apply={apply}
                      roster={state.roster}
                      setRoster={changeRoster}
                    />
                  )}
                </VStack>
              </section>
              <Text type="supporting">
                Mobius Interlude · PvE ·{' '}
                {game.state
                  ? 'Дані з гри доступні лише для читання. Ручні зміни зберігаються окремо.'
                  : linkedFile || brokenLink
                    ? 'Зміни діють у цій вкладці. Щоб залишити їх, натисни «Зберегти набір».'
                    : storage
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
  const game = useGameParty()
  return (
    <Theme theme={themes.gothic} mode="dark">
      <Content key={game.key} game={game} />
    </Theme>
  )
}
