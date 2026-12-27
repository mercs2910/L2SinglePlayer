import {
  calculate,
  db,
  fitSupport,
  learned,
  normalize,
  orderedBuffs,
  supportJobs,
  supportPool,
  tankCycle,
  type Build,
  type Supporter,
  attackName,
} from './engine.ts'
import { matches, roleFor, type Request } from './advisor.ts'
import { equipmentAtLevel } from './equipment.ts'
import { planFor, type Report } from './advisor-report.ts'
import type { PartyPlan } from './party-advisor.ts'

// Keep the actual lineup, including a chosen runner-up. The same professions
// can occupy several seats, so levels always follow seat indices, not job IDs.
export type LevelSource = {
  request: Request
  players: Supporter[]
  builds: Build[]
  equipment: Build[]
  kept: number[][]
}
export type LevelPreview = {
  source: LevelSource
  request: Request
  report: Report
  previous: Build[]
  previousPlayers: Supporter[]
  skipped: number[]
  autoGear: boolean
}

const ownSkills = (b: Build) => orderedBuffs(b).filter((id) => db.effects[id].category === 'self')

export function levelSource(
  request: Request,
  plan: PartyPlan,
  builds = plan.characters.map((c) => c.result.build),
  equipment = builds,
): LevelSource {
  const players = builds.map(({ job, level }) => ({ job, level }))
  if (!request.members) players.push(...plan.extra)
  const kept = builds.map((b, i) => {
    const original = plan.characters[i].result.priorities
    const locked = request.keep
      ? original
          .filter((p) => p.locked && !request.require?.some((id) => matches(p.id, id)))
          .map((p) => p.id)
      : []
    return request.self ? locked : [...new Set([...locked, ...ownSkills(b)])]
  })
  return { request, players, builds, equipment, kept }
}

// The main calculator also allows a direct selection without an advisor plan.
export function rosterSource(b: Build, roster: Supporter[], equipment = b): LevelSource {
  return {
    request: { role: roleFor(b.job) },
    players: [{ job: b.job, level: b.level }, ...roster],
    builds: [b],
    equipment: [equipment],
    kept: [ownSkills(b)],
  }
}

export function previewLevels(
  source: LevelSource,
  levels: number[],
  previous = source.builds,
  autoGear = true,
  previousPlayers = source.players,
): LevelPreview {
  if (
    levels.length !== source.players.length ||
    levels.some((x) => !Number.isInteger(x) || x < 1 || x > db.limits.MaximumPlayerLevel)
  )
    throw new Error('Перевір рівні учасників.')
  const players = source.players.map(({ job }, i) => ({ job, level: levels[i] }))
  const { members, goal, role, self, free, music, focus, exclude, require: required } = source.request
  const team = players.slice(members?.length ?? 1)
  const request: Request = {
    mode: 'fixed',
    team,
    self,
    free,
    music,
    focus,
    exclude,
    keep: source.kept.some((ids) => ids.length > 0),
    ...(members
      ? { goal, members: members.map((m, i) => ({ ...m, ...players[i] })) }
      : { ...players[0], role }),
  }
  const casters = members ? players.filter((m) => supportJobs.includes(m.job)) : team
  const pool = supportPool(casters, members ? undefined : players[0]) ?? {}
  // Always start with the original loadout. Otherwise visiting a lower level
  // would permanently forget a learned spell or its higher rank on the way up.
  const gear = source.builds.map((b, i) => {
    const selfBefore = learned(b),
      selfAfter = learned(players[i])
    const buffs = Object.fromEntries(
      source.kept[i]
        .filter((id) => b.buffs[id])
        .map((id) => {
          // A manually chosen lower rank stays lower. A skill at its learned
          // maximum follows the new maximum in either direction.
          const rank = b.buffs[id]
          const promoteSelf = db.effects[id].category === 'self' && rank === selfBefore[id]
          return [id, promoteSelf ? (selfAfter[id] ?? 0) : rank]
        }),
    )
    // Equipment affects passives, weapon restrictions and the value of buffs.
    // Equip it before filtering skills and optimising the new build.
    const base = source.equipment[i]
    const equipment = equipmentAtLevel(base, autoGear ? players[i].level : base.level)
    const next = normalize({ ...b, ...players[i], ...equipment, buffs, buffOrder: source.kept[i] })
    return fitSupport(next, pool)
  })
  const skipped: number[] = []
  if (required?.length) {
    const available = Object.keys(pool).map(Number)
    request.require = required.filter((id) => {
      const known =
        db.effects[id].category === 'self'
          ? gear.every((b) => learned(b)[id])
          : available.some((actual) => matches(actual, id))
      if (!known) skipped.push(id)
      return known
    })
  }
  const report = planFor(gear[0], team, request, gear)
  if (skipped.length)
    report.conditions.push('Поки недоступно · ' + skipped.map((id) => db.effects[id].name).join(', '))
  return { source, request, report, previous, previousPlayers, skipped, autoGear }
}

function average(b: Build) {
  const dps = calculate(b).dps
  return tankCycle(b, dps)?.average ?? dps
}

export function levelChanges(before: Build, after: Build) {
  const changes: string[] = []
  for (const id of new Set([...orderedBuffs(before), ...orderedBuffs(after)])) {
    const old = before.buffs[id],
      next = after.buffs[id]
    if (old === next) continue
    const name = db.effects[id].name
    changes.push(!next ? '− ' + name : !old ? '+ ' + name + ' ' + next : name + ' ' + old + ' → ' + next)
  }
  if (before.spell !== after.spell)
    changes.push(after.spell ? '+ ' + attackName(after) : 'Перехід на автоатаку')
  return { changes, delta: average(after) - average(before) }
}
