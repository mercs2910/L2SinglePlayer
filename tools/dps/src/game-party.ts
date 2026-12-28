import {
  attrs,
  calculate,
  clamp,
  db,
  initial,
  lineage,
  normalize,
  restoreSupporters,
  type Build,
  type Training,
} from './engine.ts'
import type { SavedSet } from './sets.ts'

type Skill = { id: number; name: string; rank: number }
export type GameMember = {
  id: number
  name: string
  job: number
  level: number
  hp: number
  equipment: { id: number; name: string; slot: string; enchant: number }[]
  skills: (Skill & { passive: boolean })[]
  effects: (Skill & { debuff: boolean })[]
  armor: number
  armorType: string
  weaponType: string
  tattoos: Build['tattoos']
  night: boolean
  shield: boolean
  shots: boolean
  spellshot: Build['spellshot']
}
export type GameSeat = { player: GameMember; build: Build; skipped: string[] }
export type GameParty = { self: number; seats: GameSeat[] }
const branches = Object.keys(db.classes)
  .map(Number)
  .filter((id) => lineage(id).length === 4)
const preferredSpell: Record<number, number> = {
  94: 1230,
  95: 1148,
  103: 1235,
  110: 1239,
  97: 11220,
  98: 11290,
  105: 11220,
  112: 11220,
}
// The advisor indexes final branches. Keep the attained profession separately,
// including a character who has not yet completed a class transfer.
function branch(p: GameMember) {
  const paths = branches.filter((j) => lineage(j).includes(p.job))
  const archers = [92, 102, 109],
    daggers = [93, 101, 108, 117]
  const jobs = p.weaponType === 'BOW' ? archers : p.weaponType === 'DAGGER' ? daggers : []
  return paths.find((j) => jobs.includes(j)) ?? paths[0]
}

function trainingFor(p: GameMember, job: number): Training {
  const ranks = new Map(p.skills.map((s) => [s.id, s.rank]))
  const active = new Map(p.effects.map((s) => [s.id, s.rank]))
  const result: Training = {
    job,
    actual: p.job,
    level: p.level,
    learn: {},
    gives: {},
    inflicts: {},
  }
  // Intersect with the class trees. The server list also includes item grants,
  // which the model already adds from the selected equipment.
  for (const id of lineage(p.job)) {
    for (const tree of ['learn', 'gives', 'inflicts'] as const) {
      const summons = new Map<number, number>()
      for (const [, skill, max] of db.classes[id][tree]) {
        const trigger = db.effects[skill]?.trigger
        let known = ranks.get(skill) ?? 0
        if (trigger && ranks.has(trigger)) known = skill === 11077 ? max : ranks.get(trigger)!
        // Each rank of Queen/Seraphim unlocks a row in the pet buff table.
        if ([4699, 4700, 4702, 4703].includes(skill)) {
          const summon = skill < 4702 ? 1331 : 1332
          const row = (summons.get(skill) ?? 0) + 1
          summons.set(skill, row)
          if ((ranks.get(summon) ?? 0) >= row) known = max
        }
        if (tree === 'learn' && db.effects[skill]?.category === 'self')
          known = Math.max(known, active.get(skill) ?? 0)
        if (known) result[tree][skill] = Math.max(result[tree][skill] ?? 0, Math.min(known, max))
      }
    }
  }
  return result
}

const positive = (n: number) => Number.isSafeInteger(n) && n > 0
function fromGame(p: GameMember): GameSeat {
  if (
    !positive(p.id) ||
    typeof p.name !== 'string' ||
    !p.name ||
    !Number.isInteger(p.job) ||
    !db.classes[p.job] ||
    !positive(p.level) ||
    p.level > db.limits.MaximumPlayerLevel ||
    !Number.isFinite(p.hp) ||
    !attrs.every((k) => Number.isInteger(p.tattoos[k])) ||
    ![0, 1, 2].includes(p.spellshot) ||
    ![p.night, p.shield, p.shots].every((x) => typeof x === 'boolean') ||
    ![...p.skills, ...p.effects].every(
      (s) => positive(s.id) && positive(s.rank) && typeof s.name === 'string',
    ) ||
    !p.equipment.every(
      (item) => positive(item.id) && typeof item.name === 'string' && Number.isInteger(item.enchant),
    )
  )
    throw new Error('Invalid game character')
  const job = branch(p),
    training = trainingFor(p, job)
  const main = p.equipment.find((item) => item.slot === 'rhand')
  const weapon = main && db.weapons[main.id] ? main.id : 0
  const armor = db.sets[p.armor] ? p.armor : 0
  const skipped = []
  if (main && !weapon) skipped.push(main.name + ' (розрахунок без зброї)')
  if (p.armor && !armor) skipped.push('Бонус комплекту №' + p.armor)
  const spell = preferredSpell[job]
  const b: Build = {
    ...initial,
    job,
    level: p.level,
    training,
    armor,
    weapon,
    partialArmor: !armor && p.armorType !== 'NONE' ? p.armorType : undefined,
    enchant: weapon ? main!.enchant : 0,
    shield: p.shield,
    jewelry: [...new Set(p.equipment.filter((item) => db.jewels[item.id]).map((item) => item.id))],
    tattoos: { ...p.tattoos },
    hp: clamp(p.hp, 1, 100),
    night: p.night,
    shots: p.shots,
    spellshot: p.spellshot,
    spell: training.learn[spell] ? spell : 0,
    buffs: {},
    buffOrder: [],
    debuffs: [],
  }
  for (const { id, rank, debuff } of p.effects) {
    const effect = db.effects[id]
    if (!effect || effect.category === 'passive') continue
    if (debuff || effect.category === 'debuff') b.debuffs.push({ id, rank, side: 'player' })
    else {
      b.buffs[id] = rank
      b.buffOrder.push(id)
    }
  }
  const build = normalize(b)
  for (const { id, name, rank } of p.effects)
    if (build.buffs[id] !== rank && !build.debuffs.some((d) => d.id === id && d.rank === rank))
      skipped.push(name)
  if (!Number.isFinite(calculate(build).dps)) throw new Error('Invalid game build')
  return { player: p, build, skipped }
}
export function readParty(data: { self: number; members: GameMember[] }, expected?: number): GameParty {
  if (
    !positive(data.self) ||
    (expected && expected !== data.self) ||
    !Array.isArray(data.members) ||
    data.members.length > 9 ||
    data.members[0]?.id !== data.self ||
    new Set(data.members.map((p) => p.id)).size !== data.members.length
  )
    throw new Error('Invalid party')
  return { self: data.self, seats: data.members.map(fromGame) }
}

export function partySupport(party: GameParty, selected: number) {
  return restoreSupporters(
    party.seats.filter(({ player }) => player.id !== selected).map(({ build }) => build),
  )
}

export function partyGear(party: GameParty, selected: number, current: Build): SavedSet[] {
  return party.seats.map(({ player, build }) => ({
    id: player.id,
    name: player.name,
    note: '',
    required: 0,
    roster: [],
    build: player.id === selected ? current : build,
  }))
}
