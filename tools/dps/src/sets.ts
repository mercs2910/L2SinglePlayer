import {
  db,
  actualClass,
  attrs,
  calculate,
  normalize,
  orderedBuffs,
  restoreSupporters,
  slots,
  supportPool,
  supportChanges,
  tankCycle,
  type Build,
  type Supporter,
  type SupportPool,
} from './engine.ts'
import { description, effectNote, fmt, profession, signed } from './format.ts'
import { roleNames, roleFor, type Member } from './advisor.ts'
import type { PartyPlan } from './party-advisor.ts'
import { validateRequest } from './advisor-request.ts'

const { classes, effects, weapons, sets, jewels, magic, monsters, limits } = db
export const setsKey = 'aden-dps-sets-1'

export type SavedSet = {
  id: number
  name: string
  note: string
  required: number
  build: Build
  roster: Supporter[]
  party?: { id: number; position: number; member: Member; goal?: 'dps' }
}

export function setTitle(b: Build) {
  return classes[actualClass(b)].name + ' ' + b.level
}

export function captureSet(build: Build, roster: Supporter[], library: SavedSet[]): SavedSet {
  const base = setTitle(build)
  const names = new Set(library.map((item) => item.name.trim()))
  let name = base
  for (let n = 2; names.has(name); n++) name = base + ' · ' + n
  return {
    id: library.reduce((id, item) => Math.max(id, item.id + 1), Date.now()),
    name,
    note: '',
    required: 0,
    build: structuredClone(build),
    roster: structuredClone(roster),
  }
}

// One storage write for the entire party. Individual sets stay editable
// through the existing library, and their IDs survive priority reordering.
export function captureParty(plan: PartyPlan, library: SavedSet[]) {
  const next = [...library]
  const used = new Set(library.map((item) => item.party?.id))
  let id = 1
  while (used.has(id)) id++
  for (const [i, { member, role, result }] of plan.characters.entries()) {
    const item = captureSet(result.build, result.roster, next)
    item.party = { id, position: i, member: { ...member, role } }
    if (plan.fighterDamage !== undefined) item.party.goal = 'dps'
    item.name = 'Пачка ' + id + ' · ' + (i + 1) + ' · ' + setTitle(item.build)
    item.required = result.priorities.filter((p) => p.locked).length
    next.push(item)
  }
  return next
}

// A damaged library must never be silently replaced with an empty one.
export function readSets(raw: string | null): SavedSet[] {
  if (raw === null) return []
  const parsed = JSON.parse(raw)
  if (!Array.isArray(parsed)) throw new Error('Invalid saved sets')
  const seen = new Set<number>()
  return parsed.map((item: SavedSet) => {
    if (
      !Number.isSafeInteger(item.id) ||
      item.id <= 0 ||
      seen.has(item.id) ||
      typeof item.name !== 'string' ||
      typeof item.note !== 'string' ||
      !Number.isInteger(item.required) ||
      !Array.isArray(item.roster)
    )
      throw new Error('Invalid saved set')
    const build = normalize(item.build)
    if (!Number.isFinite(calculate(build).dps)) throw new Error('Invalid saved build')
    if (item.party) {
      const { id, position, member } = item.party
      if (
        !Number.isSafeInteger(id) ||
        id < 1 ||
        !Number.isInteger(position) ||
        position < 0 ||
        position > 8 ||
        (item.party.goal !== undefined && item.party.goal !== 'dps') ||
        member?.job !== build.job ||
        member?.level !== build.level
      )
        throw new Error('Invalid party member')
      validateRequest({ members: [member] })
    }
    seen.add(item.id)
    return {
      ...item,
      build,
      roster: restoreSupporters(item.roster),
      required: Math.max(0, Math.min(item.required, build.buffOrder.length)),
    }
  })
}

export function moveItem<T>(list: T[], from: number, to: number) {
  if (from === to || from < 0 || to < 0 || from >= list.length || to >= list.length) return list
  const next = list.slice()
  next.splice(to, 0, ...next.splice(from, 1))
  return next
}

export function effectKind(id: number) {
  const e = effects[id]
  if (e.toggle) return 'Перемикач без слота'
  if (e.category === 'self') return 'Власний баф'
  if (e.tank) return 'Групове вміння танка'
  if (e.pair) return e.category === 'music' ? 'Ритм' : 'Комбінований баф'
  if (e.category === 'music') return e.name.startsWith('Song') ? 'Пісня' : 'Танець'
  return 'Баф'
}

export function rosterText(roster: Supporter[]) {
  return (
    roster.map(({ job, level }) => profession(job) + ' ' + level).join(', ') ||
    'Без обмежень за професіями'
  )
}

function sources(
  id: number,
  rank: number,
  pool: SupportPool | null,
  changes: ReturnType<typeof supportChanges>,
) {
  if (effects[id].category === 'self') return ''
  const next = changes.get(id)
  if (next && next.id !== id) return 'Заміна на сервері — ' + skillText(next.id, next.rank)
  if (!pool) return next === null ? 'Поступається місцем важливішому стихійному ритму' : ''
  const skill = pool[id]
  if (!skill) return 'Група не має цього вміння, запропонуй заміну'
  const available = Object.entries(skill.sources)
    .filter(([, max]) => max >= Math.min(rank, skill.max))
    .map(([job]) => profession(+job))
    .join(' або ')
  return skill.max >= rank ? available : `Група дає лише рів. ${skill.max} (${available})`
}

const details = (...parts: string[]) => parts.filter(Boolean).join(' · ')
const skillText = (id: number, rank: number) => `${effects[id].name} (ID ${id}, рів. ${rank})`

export function debuffText(b: Build) {
  return b.debuffs.map(({ id, rank, side }) =>
    details(
      side === 'target' ? 'На цілі' : 'На персонажі',
      skillText(id, rank),
      description(b, id, rank),
      effectNote(id, rank),
    ),
  )
}

function exampleText(item: SavedSet, index: number) {
  const { build: b, name, required, roster, note } = item
  const result = calculate(b)
  const pool = supportPool(roster, b)
  const changes = supportChanges(b, pool)
  const cycle = tankCycle(b, result.dps)
  const space = slots(b)
  const target = monsters[b.target]
  const defence = target ?? b.custom
  const mode = b.spell
    ? details(
        `${magic[b.spell].name} рів. ${result.ranks[b.spell]}`,
        ['без зарядів', 'SpS', 'BSpS'][b.spellshot],
      )
    : details(
        'Автоатака',
        b.shots ? 'Soulshot' : 'без зарядів',
        { front: 'у лоб', side: 'збоку', back: 'зі спини' }[b.position],
        b.night ? 'ніч' : 'день',
      )
  const priorities = orderedBuffs(b).map((id, i) => {
    const rank = b.buffs[id]
    const prefix = i < required ? '[Обов’язково] ' : ''
    return details(
      `${i + 1}. ${prefix}${skillText(id, rank)}`,
      effectKind(id),
      sources(id, rank, pool, changes),
      effectNote(id, rank),
      description(b, id, rank) || 'Без ефекту за цих умов',
    )
  })
  const jewelry = b.jewelry.map((id) => jewels[id].name).join(', ') || 'немає'
  const targetName = target ? `${target.name} (ID ${b.target})` : 'власна'
  const protection = [
    'P.Def ' + fmt(defence.pDef, 1),
    'M.Def ' + fmt(defence.mDef, 1),
    'ухилення ' + fmt(defence.rEvas, 1),
  ].join(', ')
  const counts = [
    `бафи ${space.used}/${space.max}`,
    `ритми, пісні й танці ${space.music}/${limits.MaxDanceAmount}`,
    `дебафи ${space.debuffs}/${limits.MaxDebuffAmount}`,
  ].join(', ')
  return [
    `Набір ${index + 1} · ${name.trim() || setTitle(b)}`,
    ...(item.party
      ? [
          details(
            'Пачка ' + item.party.id,
            'Учасник ' + (item.party.position + 1),
            'Роль — ' + roleNames[item.party.member.role ?? roleFor(b.job)],
            'Пріоритет ×' + (item.party.member.weight ?? 1),
          ),
        ]
      : []),
    ...(note.trim() ? ['Мої побажання — ' + note.trim()] : []),
    details(
      'Персонаж — ' + setTitle(b),
      mode,
      `HP ${b.hp}%`,
      'пасивні вміння ' + (b.passives ? 'увімкнено' : 'вимкнено'),
    ),
    `Зброя — ${weapons[b.weapon].name} +${b.enchant} (ID ${b.weapon})`,
    `Броня — ${sets[b.armor]?.name ?? 'без комплекту'} · Біжутерія — ${jewelry}`,
    'Тату — ' + attrs.map((attr) => attr + ' ' + signed(b.tattoos[attr])).join(', '),
    `Ціль — ${targetName} рів. ${defence.level} · до дебафів ${protection}`,
    'Сапорти — ' + rosterText(roster),
    'Слоти — ' + counts,
    `Оцінка калькулятора — ${fmt(result.dps, 1)} DPS · шанс кріта ${fmt(result.crit * 100, 1)}%`,
    ...(cycle
      ? [
          `DPS вище діє під час ${cycle.name}. З одним танком за умови застосування кожні ${cycle.reuse} с на ${cycle.duration} с середній DPS — ${fmt(cycle.average, 1)}. Одночасно діє тільки одне підсилення танка.`,
        ]
      : []),
    '',
    ...(priorities.length ? ['Мій порядок важливості', ...priorities] : ['Бафи не вибрані.']),
    ...(b.debuffs.length ? ['', 'Дебафи як умови бою', ...debuffText(b)] : []),
  ].join('\n')
}

export function forAI(items: SavedSet[]) {
  return [
    'Lineage II Interlude · Echoes of Aden · PvE',
    'Використай мої набори як приклади для підбору схожого білда.',
    ...(items.some((item) => item.party)
      ? [
          'Набори однієї пачки — одночасні учасники. Підбери спільні ефекти для всієї пачки та окремі доповнення для кожної ролі. Врахуй пріоритет кожного учасника.',
        ]
      : items.length > 1
        ? ['Коли підходять кілька прикладів, віддавай перевагу тому, що вище у списку.']
        : []),
    'У кожному наборі №1 — найважливіше вміння. Що більший номер, то нижчий пріоритет. Дотримуйся цього порядку незалежно від приросту DPS.',
    'Збережи все позначене «Обов’язково». Якщо бракує місця, прибирай з кінця відповідної групи слотів. Перемикачі не займають слотів.',
    'Комбінований баф або ритм займає одне місце й успадковує найвищий пріоритет складових. Не додавай їх повторно. Масова версія дає той самий ефект. Обери щонайбільше один стихійний ритм.',
    'Врахуй професії та рівні сапортів. Якщо обов’язковий баф недоступний, поясни причину й запропонуй заміну. Дебафи описують умови бою.',
    '',
    items.map(exampleText).join('\n\n---\n\n'),
  ].join('\n')
}
