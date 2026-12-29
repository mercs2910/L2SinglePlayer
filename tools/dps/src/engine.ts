import { gunzipSync, strFromU8 } from 'fflate/browser'
import snapshot from './server.json' with { type: 'json' }

export const attrs = ['STR', 'DEX', 'INT', 'WIT'] as const
type Attr = (typeof attrs)[number]
type Base = Record<Attr, number>
type Ranks = Record<number, number>
export type Condition = {
  kind?: string
  also?: string[]
  active_effect_id?: string
  hp?: string
  slot?: string
  behind?: string
  front?: string
  night?: string
  invert?: boolean
}
type Modifier = [string, 'add' | 'sub' | 'mul' | 'div' | 'set', number[], Condition]
export type Effect = {
  id: number
  name: string
  max: number
  group: string
  pair?: { types: string[]; replaces: number[]; strength: number[]; note: string; tooltip: string[] }
  massOf?: number
  separate?: boolean
  situational?: boolean
  other?: boolean
  trigger?: number
  counter?: Modifier[]
  knight?: boolean
  ore?: number[]
  durations?: number[]
  reuse?: number[]
  party?: boolean
  servitor?: boolean
  removable?: boolean
  clan?: boolean
  mp?: number[]
  hp?: number[]
  duration?: number
  tank?: {
    job: number
    levels: number[]
    reuse: number[]
    cost: number[]
    power?: number[]
    tooltip: string[]
  }
  toggle: boolean
  category: 'music' | 'support' | 'passive' | 'self' | 'debuff'
  requires: Condition
  mods: Modifier[]
  details?: Modifier[]
  defence?: Modifier[]
}
type Equipment = { name: string; grade: string; skills: [number, number, number][] }
type Weapon = Equipment & {
  id: number
  kind: string
  two: boolean
  reuse: number
  pa: number
  ma: number
  crit: number
  acc: number
  speed: number
  rand: number
}
type Servitor = Weapon & { level: number; keep: number; base: Base }
type Armor = Equipment & { kind: string; base: Partial<Base> }
type SkillTree = [level: number, skill: number, rank: number][]
type Job = {
  name: string
  base: Base
  parent: number
  learn: SkillTree
  gives: SkillTree
  inflicts: SkillTree
}
type Spell = {
  name: string
  power: number[]
  level: number[]
  element: number
  elementPower: number
  cast: number
  reuse: number[]
  fixed: boolean
}
type Monster = { name: string; level: number; pDef: number; mDef: number; rEvas: number } & Partial<
  Record<string, number>
>
type Catalog = {
  classes: Record<number, Job>
  weapons: Record<number, Weapon>
  sets: Record<number, Armor>
  kits: Record<number, { tiers: [number, number, number][]; dyes: [number, Base, string][] }>
  jewels: Record<number, Equipment>
  effects: Record<number, Effect>
  magic: Record<number, Spell>
  servitors: Record<number, Servitor[]>
  monsters: Record<number, Monster>
  limits: typeof snapshot.limits
  bonus: Record<Attr, Ranks>
  hit: Record<string, number>
  support: number[]
  debuffs: number[]
  icons: Record<number, string>
}
function readTables(): Catalog {
  const bytes = Uint8Array.from(atob(snapshot.tables), (c) => c.charCodeAt(0))
  return { ...JSON.parse(strFromU8(gunzipSync(bytes))), limits: snapshot.limits, icons: snapshot.icons }
}
export const db = readTables()
// The unarmed template is shared by all professions except for the mystic
// families' lower base P.Atk, applied in stats(). Never invent a weapon.
db.weapons[0] = {
  id: 0,
  name: 'Без зброї',
  kind: 'FIST',
  grade: 'NONE',
  two: false,
  reuse: 0,
  pa: 4,
  ma: 6,
  speed: 300,
  acc: 0,
  crit: 4,
  rand: 10,
  skills: [],
}
const { classes, weapons, sets, jewels, effects, magic, servitors, limits, bonus } = db
export type Side = 'player' | 'target'
export type Debuff = { id: number; rank: number; side: Side }
// Exact ranks from a game character apply only at that profession and level.
// A hypothetical level preview still uses the normal progression tables.
export type Training = {
  job: number
  level: number
  actual: number
  learn: Ranks
  gives: Ranks
  inflicts: Ranks
}
export type Build = {
  training?: Training
  partialArmor?: string
  job: number
  level: number
  weapon: number
  armor: number
  shield?: boolean
  enchant: number
  jewelry: number[]
  tattoos: Base
  hp: number
  night: boolean
  position: 'front' | 'side' | 'back'
  shots: boolean
  spell: number
  spellshot: 0 | 1 | 2
  target: number
  custom: { level: number; pDef: number; mDef: number; rEvas: number; undead?: number }
  targetLowHp?: boolean
  buffs: Ranks
  buffOrder: number[]
  debuffs: Debuff[]
  passives: boolean
}
export const initial: Build = {
  job: 92,
  level: 78,
  weapon: 7577,
  armor: 57,
  enchant: 3,
  jewelry: [],
  tattoos: { STR: 5, DEX: 4, INT: 0, WIT: 0 },
  hp: 100,
  night: false,
  position: 'front',
  shots: true,
  spell: 0,
  spellshot: 2,
  target: 21327,
  targetLowHp: false,
  custom: { level: 78, pDef: 500, mDef: 400, rEvas: 116 },
  buffs: {},
  buffOrder: [],
  debuffs: [],
  passives: true,
}
export const grades = ['NONE', 'D', 'C', 'B', 'A', 'S']
export const clamp = (x: number, min: number, max: number) => Math.max(min, Math.min(max, x))
const at = (a: number[], rank: number) => (a.length === 1 ? a[0] : a[rank - 1])

export type Supporter = Pick<Build, 'job' | 'level' | 'training'>
export type SupportPool = Record<number, { max: number; sources: Ranks }>

export function trainingOf(b: Supporter) {
  const t = b.training
  return t && t.job === b.job && t.level === b.level ? t : undefined
}

export function learned(b: Supporter, tree: 'learn' | 'gives' | 'inflicts' = 'learn') {
  const trained = trainingOf(b)
  // supportPool removes superseded skills from its private copy.
  if (trained) return { ...trained[tree] }
  const ranks: Ranks = {}
  // job remembers the chosen branch. Only the class attained at this level
  // and its ancestors can contribute skills, even for early custom grants.
  for (let id = actualClass(b); id !== -1; id = classes[id].parent) {
    for (const [level, skill, rank] of classes[id][tree]) {
      if (level <= b.level) ranks[skill] = Math.max(ranks[skill] ?? 0, rank)
    }
  }
  return ranks
}
export function lineage(id: number): number[] {
  return classes[id].parent === -1 ? [id] : [...lineage(classes[id].parent), id]
}

// Each profession is represented by its final class, including both earlier
// occupations. The level of its caster is independent of the damage dealer.
export const supportJobs = Object.keys(classes)
  .map(Number)
  .filter((job) => {
    const path = lineage(job)
    return path.length === 4 && path.some((i) => classes[i].gives.length)
  })

export function restoreSupporters(saved: Supporter[] = []) {
  const roster: Supporter[] = []
  if (!Array.isArray(saved)) return roster
  for (const member of saved) {
    if (!supportJobs.includes(member?.job)) continue
    const level = Number.isInteger(member.level) ? member.level : limits.MaximumPlayerLevel
    const training = trainingOf(member)
    const prior = roster.find((s) => s.job === member.job)
    if (prior) {
      // The filter has one row per profession, but live casters of the same
      // class can know different skills. Keep the best rank of each spell.
      if (training && prior.training) {
        const combined = structuredClone(prior.level > level ? prior.training : training)
        for (const tree of ['gives', 'inflicts'] as const)
          for (const source of [prior.training, training])
            for (const [id, rank] of Object.entries(source[tree]))
              combined[tree][+id] = Math.max(combined[tree][+id] ?? 0, rank)
        prior.training = combined
        prior.level = combined.level
      }
      continue
    }
    roster.push({
      job: member.job,
      level: clamp(level, 1, limits.MaximumPlayerLevel),
      ...(training && { training }),
    })
  }
  return roster
}

export const tankSkills = [...db.support, ...db.debuffs].filter(
  (id) => effects[id].tank || effects[id].knight,
)
export function ownTankSkills(b: Supporter): Ranks {
  const known = learned(b, 'gives')
  return Object.fromEntries(
    tankSkills.filter((id) => known[id] && !effects[id].other).map((id) => [id, known[id]]),
  )
}

export function ownPartySkills(b: Supporter) {
  return b.job === 117 || b.job === 118 ? learned(b, 'gives') : ownTankSkills(b)
}

function addSource(pool: SupportPool, job: number, id: number, rank: number) {
  const item = (pool[id] ??= { max: 0, sources: {} })
  item.sources[job] = Math.max(item.sources[job] ?? 0, rank)
  item.max = Math.max(item.max, rank)
}

export function targetDebuffs(roster: Supporter[]) {
  const pool: SupportPool = {}
  for (const member of roster)
    for (const [id, rank] of Object.entries(learned(member, 'inflicts')))
      addSource(pool, member.job, +id, rank)
  return pool
}

// null means no filter. An empty pool means the selected casters know no buffs yet.
export function supportPool(roster: Supporter[], player?: Supporter): SupportPool | null {
  if (!roster.length) return null
  const pool: SupportPool = {}
  function include(member: Supporter, known: Ranks) {
    // Skill lists resolve replacements per caster. One bard or shaman may
    // already have the upgrade while another party member still knows a half.
    for (const id of Object.keys(known).map(Number))
      for (const old of effects[id].pair?.replaces ?? []) delete known[old]
    for (const [id, rank] of Object.entries(known)) addSource(pool, member.job, +id, rank)
  }
  for (const member of roster) include(member, learned(member, 'gives'))
  if (player) include(player, ownPartySkills(player))
  return pool
}

// The unfiltered catalogue also keeps older ranks for comparison and for
// opening builds saved before the server gave these spells a replacement.
const endgame = supportPool(supportJobs.map((job) => ({ job, level: limits.MaximumPlayerLevel })))!
export const legacySkills = new Set(db.support.filter((id) => !endgame[id]))

export function unavailableBuffs(b: Build, pool: SupportPool | null) {
  if (!pool) return []
  return orderedBuffs(b).filter(
    (id) => effects[id].category !== 'self' && b.buffs[id] > (pool[id]?.max ?? 0),
  )
}

export function effectTypes(id: number) {
  const e = effects[id]
  // Angelic Icon supersedes Flame Icon only on the paladin using it.
  // It can coexist with Touch of Eva and Spirit of Shillien.
  if (id === 406 || id === 11051) return [e.group, '406/11051']
  // AiOrcs.apart applies both ways, independently of the XML abnormal
  // types. Protection Shield conflicts with the defensive half only.
  if (id === 11363) return [e.group, 'orc/counter', 'orc/shield']
  if (id === 11352 || e.group === 'COUNTER_CRITICAL') return [e.group, 'orc/counter']
  if ([1391, 11354, 1389, 21389].includes(id)) return [e.group, 'orc/shield']
  return e.pair?.types ?? [e.group]
}

export const takesNoSlot = (e: Effect) => !!(e.toggle || e.separate)
export const removableBerserker = (e: Effect) =>
  !!(e.party && e.removable && (e.group === 'BERSERKER' || e.id === 11107))

export const durationAt = (e: Effect, rank: number) => e.durations?.[rank - 1] ?? e.duration ?? 0
export const reuseAt = (e: Effect, rank: number) => (e.reuse ? at(e.reuse, rank) : 0)
export function uptimeFor(id: number, rank: number) {
  const e = effects[id]
  if (id === 11061) return 0.5
  if (!(e.tank || id === 11107 || id === 11106 || id === 406 || e.situational)) return 1
  const duration = durationAt(e, rank),
    reuse = reuseAt(e, rank)
  return duration && duration < reuse ? duration / reuse : 1
}

export function overlaps(a: number, b: number) {
  return effectTypes(a).some((type) => effectTypes(b).includes(type))
}

function strength(id: number, rank: number) {
  const pair = effects[id].pair
  return pair ? at(pair.strength, rank) : 0
}

// The same effect can be learned under a different skill ID. An abnormal
// type alone would also equate unrelated choices such as Fire and Water.
const equivalents: Record<number, number> = {
  1261: 1062,
  11350: 1062,
  11353: 1390,
  11354: 1391,
  11355: 1363,
}
export function castFamily(id: number) {
  const base = effects[id].massOf ?? id
  return equivalents[base] ?? base
}

// A saved shortcut has a specific upgrade. Do not replace unrelated effects
// just because they also use the same slot (e.g. two different prophecies).
function supportReplacement(b: Build, id: number, pool: SupportPool) {
  if (pool[id]) return { id, rank: Math.min(b.buffs[id], pool[id].max) }
  const base = effects[id].massOf ?? id
  const sameCast = (e: Effect) =>
    e.party === effects[id].party &&
    e.clan === effects[id].clan &&
    (castFamily(e.id) === castFamily(id) || !!e.massOf === !!effects[id].massOf)
  const options = Object.keys(pool)
    .map(Number)
    .filter((next) => {
      const candidate = effects[next]
      if (castFamily(next) === castFamily(id)) return true
      const replaces =
        candidate.pair?.replaces.includes(id) ||
        effects[candidate.massOf ?? next].pair?.replaces.includes(base)
      return replaces && !buffBlocker(b, next, pool[next].max)
    })
  const [next] = options.sort(
    (a, b) =>
      strength(b, pool[b].max) - strength(a, pool[a].max) ||
      (castFamily(a) === castFamily(b) ? pool[b].max - pool[a].max : 0) ||
      Number(sameCast(effects[b])) - Number(sameCast(effects[a])),
  )
  if (!next) return null
  return {
    id: next,
    rank:
      (effects[next].massOf ?? next) === base ? Math.min(b.buffs[id], pool[next].max) : pool[next].max,
  }
}

export function supportChanges(b: Build, pool: SupportPool | null) {
  const ids = pool ? unavailableBuffs(b, pool) : orderedBuffs(b).filter((id) => legacySkills.has(id))
  const changes = new Map<number, ReturnType<typeof supportReplacement>>()
  const claimed = new Map<string, { id: number; rank: number }>()
  for (const id of ids) {
    const next = supportReplacement(b, id, pool ?? endgame)
    if (!next) {
      // Without a roster, keep any spell without a valid upgrade.
      if (pool) changes.set(id, null)
      continue
    }
    const group = effects[next.id].group
    // The two halves can point to different casters of the same combined
    // buff. Keep the higher-priority choice, including its single/mass form.
    // Different elemental wards compete for one slot and cannot be merged.
    const first = claimed.get(group)
    if (!first) claimed.set(group, next)
    changes.set(
      id,
      first && group === 'SONG_OF_ELEMENTAL' && first.id !== next.id ? null : (first ?? next),
    )
  }
  return changes
}

export function fitSupport(b: Build, pool: SupportPool | null) {
  const changes = supportChanges(b, pool)
  if (!changes.size) return b
  let build: Build = { ...b, buffs: {}, buffOrder: [] }
  for (const id of orderedBuffs(b)) {
    const item = changes.has(id) ? changes.get(id) : { id, rank: b.buffs[id] }
    if (item && !build.buffs[item.id]) build = withBuff(build, item.id, item.rank)
  }
  return build
}

export function actualClass(b: Supporter) {
  const trained = trainingOf(b)
  if (trained && classes[trained.actual]) return trained.actual
  const path = lineage(b.job)
  return path[Math.min(path.length - 1, b.level >= 76 ? 3 : b.level >= 40 ? 2 : b.level >= 20 ? 1 : 0)]
}

// A chosen summon skill replaces the hero with the servitor: the weapon,
// armour, passives and own buffs of the owner give it nothing.
export function servitorOf(b: Build) {
  return servitors[b.spell]?.[(learned(b)[b.spell] ?? 0) - 1]
}
export const casts = (b: Build) => !!magic[b.spell]
export const attackName = (b: Build) => magic[b.spell]?.name ?? servitorOf(b)?.name ?? 'Автоатака'

// The share of the experience left to the owner counts as in AiPet.score.
export function bestServitor(b: Build) {
  const known = learned(b)
  const damage = (spell: number) =>
    calculate({ ...b, spell }).dps * (0.25 + 0.75 * servitorOf({ ...b, spell })!.keep)
  return Object.keys(servitors)
    .map(Number)
    .filter((id) => known[id])
    .reduce((best, id) => (!best || damage(id) > damage(best) ? id : best), 0)
}

// The Queen, the Seraphim and the fighting servitor of one summoner are never
// out together, so his own servitor misses their buffs.
const ownQueen = (b: Build, id: number) =>
  !!servitors[b.spell] && [4699, 4700, 4702, 4703].includes(id) && !!learned(b, 'gives')[id]

export function usable(b: Build, id: number) {
  const e = effects[id]
  return (e.category !== 'self' || !!e.servitor === !!servitors[b.spell]) && meets(b, e.requires)
}

export function canEquipShield(b: Build) {
  const weapon = weapons[b.weapon]
  return !weapon.two && ['SWORD', 'BLUNT', 'DAGGER'].includes(weapon.kind)
}

export const hasShield = (b: Build) => canEquipShield(b) && (b.shield ?? true)

export function meets(b: Build, c: Condition, side: Side = 'player') {
  if (!Object.keys(c).length) return true
  const pet = servitorOf(b),
    w = pet ?? weapons[b.weapon]
  const matches = (kind: string) =>
    kind
      .split(',')
      .some(
        (k) =>
          k === w.kind ||
          (!pet && (k === (sets[b.armor]?.kind ?? b.partialArmor) || (k === 'SHIELD' && hasShield(b)))),
      )
  const ok =
    (!c.kind || matches(c.kind)) &&
    (!c.also || c.also.every(matches)) &&
    (!c.active_effect_id ||
      b.debuffs.some((d) => d.side === side && d.id === Number(c.active_effect_id))) &&
    (!c.slot || (c.slot === 'lrhand' && w.two)) &&
    (!c.hp || b.hp <= Number(c.hp)) &&
    (!c.night || b.night === (c.night === 'true')) &&
    (!c.front || (b.position === 'front') === (c.front === 'true')) &&
    (!c.behind || (b.position === 'back') === (c.behind === 'true'))
  return c.invert ? !ok : ok
}

// Older saved builds only had the rank map. Keep their effects and remember
// insertion order for the icon strips (numeric object keys sort by skill ID).
export function orderedBuffs(b: Build) {
  const ids = new Set([...(b.buffOrder ?? []), ...Object.keys(b.buffs).map(Number)])
  return [...ids].filter((i) => b.buffs[i] && effects[i])
}

export function slots(b: Build) {
  const active = orderedBuffs(b).map((i) => effects[i])
  const max = limits.MaxBuffAmount
  const music = active.filter((e) => e.category === 'music').length
  const used = active.filter((e) => !takesNoSlot(e) && e.category !== 'music').length
  const debuffs = b.debuffs.length
  return {
    max,
    music,
    used,
    debuffs,
    canAdd: (e: Effect) => {
      if (takesNoSlot(e)) return true
      if (e.category === 'debuff') return debuffs < limits.MaxDebuffAmount
      const song = e.category === 'music'
      if (
        active.some((v) => !takesNoSlot(v) && overlaps(v.id, e.id) && (v.category === 'music') === song)
      )
        return true
      return song ? music < limits.MaxDanceAmount : used < max
    },
  }
}

// Mirrors AiCombined.accept. A pair blocks either original while it lasts,
// and a blocking debuff on the player prevents the pair from being applied.
export function buffBlocker(b: Build, id: number, rank: number) {
  const incoming = effects[id]
  if (id === 11051 && b.buffs[406]) return 406
  if (incoming.pair) {
    const blocked = b.debuffs.find((d) => d.side === 'player' && overlaps(d.id, id))
    if (blocked) return blocked.id
  }
  return orderedBuffs(b).find(
    (old) =>
      old !== id &&
      effects[old].pair &&
      overlaps(old, id) &&
      (!incoming.pair || strength(old, b.buffs[old]) > strength(id, rank)),
  )
}

export function withBuff(b: Build, id: number, rank: number): Build {
  const e = effects[id]
  if (!e || e.category === 'debuff' || e.category === 'passive') return b
  rank = Math.min(rank, e.max)
  if (rank > 0 && (!slots(b).canAdd(e) || buffBlocker(b, id, rank))) return b
  const buffs = { ...b.buffs }
  const buffOrder: number[] = []
  for (const old of orderedBuffs(b)) {
    if (old !== id && (rank <= 0 || !overlaps(old, id))) buffOrder.push(old)
    else {
      delete buffs[old]
      // A merged pair inherits the position of its highest-priority half.
      if (rank > 0 && !buffOrder.includes(id)) buffOrder.push(id)
    }
  }
  if (rank <= 0) return { ...b, buffs, buffOrder }
  if (!buffOrder.includes(id)) buffOrder.push(id)
  buffs[id] = rank
  const debuffs = b.debuffs.filter((d) => d.side !== 'player' || !overlaps(d.id, id))
  return { ...b, buffs, buffOrder, debuffs }
}

// A group is exclusive on one actor only. The same spell may be active on
// both actors. Replacing an existing group also works with four occupied slots.
export function withDebuff(b: Build, id: number, rank: number, side: Side): Build {
  const e = effects[id]
  if (e?.category !== 'debuff' || (side !== 'player' && side !== 'target')) return b
  const debuffs = [...b.debuffs]
  const index = debuffs.findIndex((d) => d.side === side && effects[d.id].group === e.group)
  if (rank <= 0) {
    if (debuffs[index]?.id !== id) return b
    debuffs.splice(index, 1)
    return { ...b, debuffs }
  }
  if (index < 0 && debuffs.length >= limits.MaxDebuffAmount) return b
  debuffs[index < 0 ? debuffs.length : index] = { id, rank: Math.min(rank, e.max), side }
  const conflict = side === 'player' && orderedBuffs(b).find((i) => overlaps(i, id))
  return { ...(conflict ? withBuff(b, conflict, 0) : b), debuffs }
}

export function validSpellTarget(b: Build, id: number) {
  return id !== 49 || !!(db.monsters[b.target] ?? b.custom).undead
}

// AiProphet.judged reads the target's health and Seal, never the caster's.
export function spellPower(b: Build, rank: number) {
  const power = at(magic[b.spell].power, rank)
  if (b.spell !== 11296) return power
  if (!b.targetLowHp) return power * 0.7
  return b.debuffs.some((d) => d.side === 'target' && d.id === 11291) ? power * 1.15 : power
}

export function normalize(b: Build) {
  const ranks = learned(b)
  let clean: Build = {
    ...b,
    spell:
      (magic[b.spell] || servitors[b.spell]) && ranks[b.spell] && validSpellTarget(b, b.spell)
        ? b.spell
        : servitors[b.spell]
          ? bestServitor(b)
          : 0,
    buffs: {},
    buffOrder: [],
    debuffs: [],
  }
  for (const id of orderedBuffs(b)) {
    const effect = effects[id]
    if (!usable(clean, id)) continue
    const max = db.support.includes(id) ? effect.max : effect.category === 'self' && ranks[id]
    if (max && b.buffs[id] > 0) clean = withBuff(clean, id, Math.min(max, b.buffs[id]))
  }
  for (const d of b.debuffs ?? []) {
    if (d.rank > 0) clean = withDebuff(clean, d.id, d.rank, d.side)
  }
  return clean
}

export function preset(b: Build, ids: number[], pool: SupportPool | null = null) {
  const ranks = learned(b)
  let next: Build = { ...b, buffs: {}, buffOrder: [] }
  if (pool) {
    // A Warcryer's Chants can fill the same slots as a Prophet's buffs.
    // Compare actual contributions instead of assuming equal ranks or bonuses.
    const groups = new Set(ids.flatMap(effectTypes))
    const matches = Object.fromEntries(
      Object.entries(pool).filter(([id]) => effectTypes(+id).some((type) => groups.has(type))),
    )
    return suggest(next, groups.size, matches)
  }
  for (const id of ids) next = withBuff(next, id, ranks[id] ?? effects[id].max)
  return normalize(next)
}

export function operations(
  b: Build,
  id: number,
  rank: number,
  field: 'mods' | 'defence' | 'details' | 'counter' = 'mods',
  side: Side = 'player',
) {
  if (ownQueen(b, id)) return []
  return (effects[id][field] ?? [])
    .filter((m) => meets(b, m[3], side))
    .map(([stat, op, vals]) => ({ stat, op, value: at(vals, rank) }))
}

// FuncEnchant uses the item's actual body part. Each point past +3 counts twice.
function enchant(w: Weapon, n: number) {
  const units = n + Math.max(0, n - 3)
  const i = grades.indexOf(w.grade)
  const p = w.kind === 'BOW' ? [4, 4, 6, 6, 8, 10] : w.two ? [2, 2, 4, 4, 5, 6] : [2, 2, 3, 3, 4, 5]
  return { p: p[i] * units, m: [2, 2, 3, 3, 3, 4][i] * units }
}

function applyOperations(a: Partial<Record<string, number>>, ops: ReturnType<typeof operations>) {
  for (const { stat, op, value } of ops) if (op === 'set') a[stat] = value
  for (const { stat, op, value } of ops) {
    if (op === 'mul') a[stat] = (a[stat] ?? 0) * value
    if (op === 'div') a[stat] = (a[stat] ?? 0) / value
  }
  for (const { stat, op, value } of ops) {
    if (op === 'add') a[stat] = (a[stat] ?? 0) + value
    if (op === 'sub') a[stat] = (a[stat] ?? 0) - value
  }
}

export function targetStats(b: Build) {
  const t: Monster = { ...(db.monsters[b.target] ?? { ...b.custom, name: 'Власна ціль' }) }
  const ops = b.debuffs
    .filter((d) => d.side === 'target')
    .flatMap((d) => operations(b, d.id, d.rank, 'defence', 'target'))
  // A missing weapon resistance is neutral (1), not zero. DefenceTrait
  // multiplies existing monster resistances before calcWeaponTraitBonus.
  for (const { stat } of ops) if (/^[A-Z]+$/.test(stat)) t[stat] ??= 1
  applyOperations(t, ops)
  return t
}

export function stats(b: Build) {
  const ranks = learned(b),
    pet = servitorOf(b),
    w = pet ?? weapons[b.weapon],
    armor = pet ? undefined : sets[b.armor],
    lvl = pet?.level ?? b.level
  const equipment: Equipment[] = [w, ...(pet ? [] : b.jewelry.map((i) => jewels[i]))]
  if (armor) equipment.push(armor)
  const penalty =
    limits.ExpertisePenalty && equipment.some((item) => grades.indexOf(item.grade) > (ranks[239] ?? 0))
  const active = { ...b.buffs }
  for (const d of b.debuffs) if (d.side === 'player') active[d.id] = d.rank
  if (b.passives && !pet)
    for (const id of Object.keys(ranks).map(Number)) {
      if (effects[id]?.category === 'passive') active[id] = ranks[id]
    }
  if (penalty) active[4267] = 1
  for (const item of equipment)
    for (const [id, rank, minimum] of item.skills) {
      if (b.enchant >= minimum) active[id] = rank
    }
  const base = { ...(pet ?? classes[actualClass(b)]).base }
  if (!pet) for (const k of attrs) base[k] = clamp(base[k] + b.tattoos[k] + (armor?.base[k] ?? 0), 1, 99)
  const dex = bonus.DEX[base.DEX],
    wit = bonus.WIT[base.WIT],
    level = (89 + lvl) / 100
  const plus = enchant(w, pet || !b.weapon ? 0 : b.enchant)
  const unarmedMystic = !pet && !b.weapon && [10, 25, 38, 49].includes(lineage(b.job)[0])
  // DocumentItem sets weapon values at order 0, base functions run at 1,
  // StatFunction applies multipliers at 20 and flat bonuses at 30.
  const a: Record<string, number> = {
    pAtk: ((unarmedMystic ? 3 : w.pa) + plus.p) * bonus.STR[base.STR] * level,
    pAtkSpd: w.speed * dex,
    mAtk: (w.ma + plus.m) * bonus.INT[base.INT] ** 2 * level ** 2,
    mAtkSpd: 333 * wit,
    accCombat: w.acc + Math.sqrt(base.DEX) * 6 + lvl + (lvl > 77 ? lvl - 76 : 0) + Math.max(0, lvl - 69),
    critRate: w.crit * dex * 10,
    critRatePos: 1,
    critDmg: 1,
    critDmgPos: 1,
    critDmgAdd: 0,
    mCritRate: wit,
    mCritPower: 1,
    castTime: 1,
    mReuse: 1,
    holyPower: 0,
    darkPower: 0,
    pveBowDmg: 1,
    pvePhysDmg: 1,
    pveMagicalDmg: 1,
  }
  const ops = Object.keys(active)
    .map(Number)
    .flatMap((i) => operations(b, i, active[i]))
  applyOperations(a, ops)
  a.accCombat = Math.round(a.accCombat)
  a.pAtk = Math.min(limits.MaxPAtk, a.pAtk)
  a.mAtk = Math.min(limits.MaxMAtk, a.mAtk)
  // PlayerStat caps the attack speed, SummonStat does not.
  a.pAtkSpd = Math.min(pet ? Infinity : limits.MaxPAtkSpeed, Math.round(a.pAtkSpd))
  a.mAtkSpd = Math.min(limits.MaxMAtkSpeed, Math.trunc(a.mAtkSpd))
  a.critRate = Math.round(Math.min(limits.MaxPCritRate, a.critRate))
  // CreatureStat H30 preserves tenths, e.g. +1.5 is +15 per thousand.
  a.mCritRate = Math.min(limits.MaxMCritRate, Math.trunc(a.mCritRate * 10))
  return { a, base, penalty, ranks, active }
}

// Integrate the discrete weapon rolls rather than sampling. The installed
// calcPhysDam rolls once unconditionally and once more when randomization is on.
const rollCache = new Map<string, number[]>()
function mean(
  damage: number,
  random: number,
  count: number,
  after: number,
  dual = false,
  physical = false,
) {
  const key = random + ':' + count
  let rolls = rollCache.get(key)
  if (!rolls) {
    rolls = [1]
    for (let i = 0; i < count; i++)
      rolls = rolls.flatMap((r) =>
        Array.from({ length: 2 * random + 1 }, (_, j) => r * (1 + (j - random) / 100)),
      )
    rollCache.set(key, rolls)
  }
  let sum = 0
  for (const factor of rolls) {
    const value = Math.floor(Math.max(physical ? 1 : 0, damage * factor) * after)
    sum += dual ? 2 * Math.floor(value / 2) : value
  }
  return sum / rolls.length
}

function attribute(diff: number) {
  if (!diff) return 1
  const change = Math.min(0.25, 0.025 + Math.sqrt(Math.abs(diff) ** 3 / 2) * 0.0001)
  return 1 + Math.sign(diff) * change
}

export function calculate(b: Build) {
  const st = stats(b),
    { a, ranks } = st
  const w = servitorOf(b) ?? weapons[b.weapon],
    t = targetStats(b)
  const spell = magic[b.spell]
  const weaponElement = a.darkPower > a.holyPower ? 'dark' : a.holyPower ? 'holy' : ''
  let regular: number, critical: number, crit: number, hit: number, cycle: number, average: number
  let dual = false,
    reuse = 0,
    cast = 0
  if (!spell) {
    // Formulas.calcHitMiss uses chance < Rnd.get(1000), so equality hits.
    const condition = (100 + db.hit[b.position] + (b.night ? db.hit.dark : 0)) / 100
    hit = (1 + clamp(Math.trunc((80 + 2 * (a.accCombat - t.rEvas)) * 10 * condition), 200, 980)) / 1000
    crit =
      clamp(
        Math.ceil(a.critRate * a.critRatePos * (t.defCritRate ?? 1) + (t.defCritRateAdd ?? 0)),
        0,
        1000,
      ) / 1000
    const pos = { front: 1, side: 1.1, back: 1.2 }[b.position]
    const damage = (76 * a.pAtk * (b.shots ? 2 : 1) * pos) / t.pDef
    const critDamage =
      2 * a.critDmg * a.critDmgPos * (t.defCritDamage ?? 1) * damage +
      (a.critDmgAdd * 77) / t.pDef +
      (t.defCritDamageAdd ?? 0)
    const trait = clamp(2 - Math.fround(t[w.kind] ?? 1), 0.05, 2)
    const element = weaponElement
      ? attribute(a[weaponElement + 'Power'] - (t[weaponElement + 'Res'] ?? 0))
      : 1
    const after = element * (w.kind === 'BOW' ? a.pveBowDmg : a.pvePhysDmg)
    dual = w.kind === 'DUAL' || w.kind === 'DUALFIST'
    const roll = (d: number) =>
      mean(d * trait, w.rand, limits.RandomizeAutoAttackDamage ? 2 : 1, after, dual, true)
    regular = roll(damage)
    critical = roll(critDamage)
    // Creature.calculateTimeBetweenAttacks + calculateReuseTime, not calcPAtkSpd.
    cast = Math.trunc(500000 / a.pAtkSpd)
    reuse = Math.trunc((w.reuse * 333) / a.pAtkSpd)
    cycle = cast + reuse
    average = hit * ((1 - crit) * regular + crit * critical)
  } else {
    const rank = ranks[b.spell],
      shot = [1, 2, 4][b.spellshot]
    const skillLevel = limits.CalculateMagicSuccessBySkillMagicLevel
      ? at(spell.level, rank) || b.level
      : b.level
    hit = limits.MagicFailures
      ? clamp(
          100 - Math.round(Math.fround(1.3 ** (t.level - skillLevel) * (t.magicSuccRes ?? 1))),
          0,
          100,
        ) / 100
      : 1
    crit = a.mCritRate / 1000
    const element = ['fire', 'water', 'wind', 'earth', 'holy', 'dark'][spell.element] ?? weaponElement
    const diff = element
      ? spell.elementPower + (a[element + 'Power'] ?? 0) - (t[element + 'Res'] ?? 0)
      : 0
    const damage = ((91 * Math.sqrt(a.mAtk * shot)) / t.mDef) * spellPower(b, rank)
    const roll = (d: number) =>
      mean(d, w.rand, limits.RandomizeMagicalSkillDamage ? 1 : 0, attribute(diff) * a.pveMagicalDmg)
    regular = roll(damage)
    critical = roll(damage * 3 * a.mCritPower)
    const half = t.level - b.level <= 9 ? hit : 0
    average =
      hit * ((1 - crit) * regular + crit * critical) +
      (1 - hit) * (half * roll(damage / 2) + (1 - half) * roll(1))
    cast = Math.max(
      550,
      Math.trunc(Math.trunc(((spell.cast * a.castTime) / a.mAtkSpd) * 333) * (b.spellshot ? 0.7 : 1)),
    )
    const delay = at(spell.reuse, rank)
    reuse = spell.fixed
      ? delay
      : Math.trunc(Math.fround(Math.trunc(delay * a.mReuse) * Math.fround(333 / a.mAtkSpd)))
    cycle = Math.max(cast, reuse)
  }
  return {
    ...st,
    target: t,
    regular,
    critical,
    crit,
    hit,
    average,
    cycle,
    cast,
    reuse,
    dual,
    dps: (average * 1000) / cycle,
  }
}

// Short effects can coexist. Use the actual damage in each combination so
// hitting a cap during one window does not also cap the other windows.
// Assume independent phases, base cooldowns for external casters and a
// single fair coin flip shared by the whole group. Tails only gives defence.
export function buffCycle(b: Build, activeDps: number) {
  const windows: { id: number; name: string; duration: number; reuse: number; part: number }[] = []
  for (const key of Object.keys(b.buffs)) {
    const id = +key,
      rank = b.buffs[id],
      e = effects[id]
    if (!e?.mods.length) continue
    const part = uptimeFor(id, rank)
    if (part >= 1) continue
    windows.push({ id, name: e.name, duration: durationAt(e, rank), reuse: reuseAt(e, rank), part })
  }
  if (!windows.length) return null
  const buffs = { ...b.buffs }
  let average = 0,
    baseline = 0
  function sample(i: number, probability: number, n: number) {
    if (i === windows.length) {
      const dps = n === i ? activeDps : calculate({ ...b, buffs }).dps
      if (!n) baseline = dps
      average += dps * probability
      return
    }
    const { id, part } = windows[i]
    sample(i + 1, probability * part, n + 1)
    delete buffs[id]
    sample(i + 1, probability * (1 - part), n)
    buffs[id] = b.buffs[id]
  }
  sample(0, 1, 0)
  return {
    ...windows[0],
    windows,
    baseline,
    average,
    summary: windows
      .map((w) =>
        w.id === 11061
          ? 'Монетка · орел 50%, решка 50%'
          : w.name + ' · ' + w.duration + ' с кожні ' + w.reuse + ' с',
      )
      .join(' · '),
  }
}

export const tankCycle = buffCycle

export function averageDps(b: Build) {
  const dps = calculate(b).dps
  return buffCycle(b, dps)?.average ?? dps
}

// Recalculate marginal DPS after each addition: a buff can lose its benefit
// when another one caps attack speed or critical rate. Never replace a choice.
export function suggest(b: Build, count: number, pool: SupportPool | null = null) {
  const ranks = learned(b)
  const own = Object.keys(ranks)
    .map(Number)
    .filter((i) => effects[i]?.category === 'self')
  const available = pool ?? endgame
  const ids = db.support.filter(
    (i) =>
      available[i] && !effects[i].situational && (!effects[i].massOf || !available[effects[i].massOf!]),
  )
  if (!pool) ids.push(...own.filter((i) => usable(b, i)))
  const groups = new Set(orderedBuffs(b).flatMap(effectTypes))
  for (const d of b.debuffs) if (d.side === 'player') groups.add(effects[d.id].group)
  let best = b,
    score = averageDps(b)
  for (let k = 0; k < count; k++) {
    const base = best,
      space = slots(base)
    let added = 0
    for (const id of ids) {
      const effect = effects[id]
      if (
        !effect.mods.length ||
        effect.situational ||
        effectTypes(id).some((type) => groups.has(type)) ||
        !space.canAdd(effect)
      )
        continue
      const trial = withBuff(base, id, available[id]?.max ?? ranks[id] ?? effect.max)
      const damage = averageDps(trial)
      if (damage > score + 1e-8) {
        best = trial
        added = id
        score = damage
      }
    }
    if (!added) break
    for (const type of effectTypes(added)) groups.add(type)
  }
  return best
}
