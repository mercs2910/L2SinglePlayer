import {
  db,
  supportJobs,
  supportPool,
  overlaps,
  type Build,
  type Supporter,
  type SupportPool,
} from './engine.ts'
import {
  makeAdvisor,
  complete,
  type Search,
  availableIds,
  matches,
  prepareHero,
  parties,
  roleFor,
  type Member,
  type Candidate,
  type Actor,
  type Recommendation,
  type Request,
  type Role,
} from './advisor.ts'
import { profession } from './format.ts'

const { effects } = db
export const maxParty = 9
export type CharacterPlan = { member: Member; role: Role; result: Recommendation }
export type SharedCast = { id: number; rank: number; source: string; gain: number }
export type PartyPlan = {
  characters: CharacterPlan[]
  common: SharedCast[]
  extra: Supporter[]
  score: number
  notes: string[]
}
export type PartyAdvice = { compared: number; variants: PartyPlan[] }
type Slot = Candidate['slot']
type Seat = {
  actor: Actor
  member: Member
  weight: number
  picks: Candidate[]
  remaining: Actor['available']
  single: Candidate[]
  score: number
}

const massSpells = new Map(
  db.support.filter((id) => effects[id].massOf).map((id) => [effects[id].massOf!, id]),
)
function providers(members: Supporter[]) {
  const available = new Map<number, Supporter>()
  for (const { job, level } of members)
    if (supportJobs.includes(job) && level > (available.get(job)?.level ?? 0))
      available.set(job, { job, level })
  return [...available.values()]
}

function accepts(seat: Seat, p: Candidate) {
  return seat.remaining[p.slot] > 0 && !seat.picks.some((other) => overlaps(p.id, other.id))
}
function include(seat: Seat, p: Candidate) {
  seat.picks.push(p)
  seat.remaining[p.slot]--
  seat.score = seat.actor.value(seat.picks).partyScore
}
function gain(seat: Seat, p: Candidate) {
  return seat.weight * (seat.actor.value([...seat.picks, p]).partyScore - seat.score)
}

// A weaker single (for instance the Bishop's early rank of Improved
// Critical Attack) might have been chosen while other players were taking
// different buffs. Reopen this family for everyone before settling on it.
function refine(seats: Seat[], group: Candidate[][], required: Set<number>) {
  const families = new Set(group.map((ps) => effects[ps[0].id].group))
  for (const name of families) {
    const family = (p: Candidate) => effects[p.id].group === name
    const old = seats.map((s) => s.picks.find(family))
    if (!old.some(Boolean) || old.some((p) => p && required.has(p.id))) continue
    const oldScore = seats.reduce((n, s) => n + s.weight * s.score, 0)
    for (const [i, s] of seats.entries()) {
      const p = old[i]
      if (!p) continue
      s.picks.splice(s.picks.indexOf(p), 1)
      s.remaining[p.slot]++
      s.score = s.actor.value(s.picks).partyScore
    }
    const base = seats.reduce((n, s) => n + s.weight * s.score, 0)
    let top = 0
    let next = seats.map((s) => {
      let value = 0,
        result: Candidate | undefined
      for (const p of s.single) {
        if (!family(p) || !accepts(s, p)) continue
        const n = gain(s, p)
        if (n > value + 1e-7) {
          value = n
          result = p
        }
      }
      top += value
      return result
    })
    for (const ps of group) {
      if (!family(ps[0]) || !seats.every((s, i) => accepts(s, ps[i]))) continue
      const n = seats.reduce((sum, s, i) => sum + gain(s, ps[i]), 0)
      if (n > top + 1e-7) {
        top = n
        next = ps
      }
    }
    const winner = top + base > oldScore + 1e-7 ? next : old
    for (const [i, p] of winner.entries()) if (p) include(seats[i], p)
  }
}

// Compare one cast affecting every member with the best individual use of
// the same slot on each member. A party-only spell never becomes a single.
function planCasts(seats: Seat[], pool: SupportPool, request: Request) {
  const ids = availableIds(pool)
  const group: Candidate[][] = []
  for (const id of ids) {
    if (!effects[id].party) continue
    const ps = seats.map((s) => s.actor.choice(id, pool[id].max))
    if (ps.every((p) => p !== null)) group.push(ps)
  }
  const individual = ids.filter((id) => !effects[id].party)
  for (const seat of seats) seat.single = seat.actor.options(pool, individual)
  const required = new Set<number>()
  for (const id of request.require ?? []) {
    const cast = group.find((ps) => ps[0].id === id) ?? group.find((ps) => matches(ps[0].id, id))
    if (cast) {
      if (required.has(cast[0].id)) continue
      if (!seats.every((s, i) => accepts(s, cast[i]))) return
      seats.forEach((s, i) => include(s, cast[i]))
      required.add(cast[0].id)
    } else {
      for (const seat of seats) {
        if (seat.actor.locked.some((old) => matches(old, id))) continue
        const p = seat.single.find((p) => p.id === id) ?? seat.single.find((p) => matches(p.id, id))
        if (!p) return
        if (seat.picks.includes(p)) continue
        if (!accepts(seat, p)) return
        include(seat, p)
        required.add(p.id)
      }
    }
  }
  // Alternate the three slot types. Recompute after every round to account
  // for non-linear hit/crit caps and the synergy between music and buffs.
  const slots: Slot[] = ['toggle', 'music', 'normal']
  let progress = true
  while (progress) {
    progress = false
    for (const slot of slots) {
      let singleGain = 0
      const best = seats.map((s) => {
        let chosen: Candidate | undefined,
          merit = 1e-7
        if (!s.remaining[slot]) return
        for (const p of s.single) {
          if (p.slot !== slot || !accepts(s, p)) continue
          const delta = gain(s, p)
          if (delta > merit) {
            merit = delta
            chosen = p
          }
        }
        if (chosen) singleGain += merit
        return chosen
      })
      let together: Candidate[] | undefined
      let max = Math.max(singleGain, 1e-7)
      for (const ps of group) {
        if (ps[0].slot !== slot || !seats.every((s, i) => accepts(s, ps[i]))) continue
        const total = seats.reduce((sum, s, i) => sum + gain(s, ps[i]), 0)
        if (total > max + 1e-7) {
          max = total
          together = ps
        }
      }
      const next = together ?? best
      for (const [i, p] of next.entries())
        if (p) {
          include(seats[i], p)
          progress = true
        }
    }
  }
  refine(seats, group, required)
  // A single-target effect can be cast as one mass spell only when it is
  // present at the same rank in every plan and that rank is actually learned.
  for (const p of seats[0].picks) {
    const mass = massSpells.get(p.id)
    if (
      !mass ||
      pool[mass]?.max !== p.rank ||
      !seats.every((s) => s.picks.some((x) => x.id === p.id && x.rank === p.rank))
    )
      continue
    const casts = seats.map((s) => s.actor.choice(mass, p.rank))
    if (!casts.every((x) => x !== null)) continue
    seats.forEach((s, i) => {
      s.picks[s.picks.findIndex((x) => x.id === p.id)] = casts[i]
    })
    if (required.delete(p.id)) required.add(mass)
  }
  return required
}

function assemble(
  seats: Seat[],
  required: Set<number>,
  extra: Supporter[],
  roster: Supporter[],
  pool: SupportPool,
  score: number,
): PartyPlan {
  const characters = seats.map(({ actor, picks, member }) => ({
    member,
    role: actor.role,
    result: actor.finish(picks, required, pool, roster, true),
  }))
  const common = seats[0].picks
    .filter((p) => effects[p.id].party)
    .map(({ id, rank }) => {
      let gain = 0
      for (const s of seats)
        gain += s.weight * (s.score - s.actor.value(s.picks.filter((p) => p.id !== id)).partyScore)
      const source = Object.entries(pool[id].sources)
        .filter(([, r]) => r >= rank)
        .map(([job]) => profession(+job))
        .join(' / ')
      return { id, rank, source, gain }
    })
    .sort((a, b) => Number(required.has(b.id)) - Number(required.has(a.id)) || b.gain - a.gain)
  const notes = [...new Set(characters.flatMap((c) => c.result.notes))]
  if (!common.length)
    notes.push(
      'Немає спільного бафа, який ця група може накласти на всіх з урахуванням місць та обмежень.',
    )
  if (characters.some((c) => c.member.weight && c.member.weight > 1))
    notes.push('Під час вибору спільних ефектів враховано підвищений пріоритет позначених учасників.')
  return { characters, common, extra, score, notes }
}

export function adviseParty(b: Build, r: Request, equipment: (Build | undefined)[] = []): PartyAdvice {
  return complete(partySearch(b, r, equipment))
}
export function* partySearch(
  b: Build,
  r: Request,
  equipment: (Build | undefined)[],
): Search<PartyAdvice> {
  const members = r.members ?? []
  if (members.length < 1 || members.length > maxParty)
    throw new Error('У групі може бути до дев’яти учасників.')
  const teams = parties(r, [], members).filter((team) => team.length + members.length >= 2)
  if (!teams.length) throw new Error('Додай ще одного учасника або увімкни пошук сапортів.')
  const actors = new Map<Member, Actor>()
  function create(member: Member, index: number) {
    let actor = actors.get(member)
    if (actor) return actor
    const saved = equipment[index]
    // A saved set contributes its equipment and personal debuffs. Every
    // member attacks the same target under the same external conditions.
    const own = saved ?? (index === 0 ? b : undefined)
    const debuffs = [
      ...b.debuffs.filter((d) => d.side === 'target'),
      ...(own?.debuffs ?? []).filter((d) => d.side === 'player'),
    ]
    if (debuffs.length > db.limits.MaxDebuffAmount)
      throw new Error(
        'У ' +
          profession(member.job) +
          ' разом із дебафами цілі понад чотири ефекти. Перевір набір і ціль.',
      )
    const current = { ...(own ?? b), target: b.target, custom: b.custom, night: b.night, debuffs }
    const options: Request = {
      ...member,
      role: member.role ?? roleFor(member.job),
      self: r.self,
      keep: !!r.keep && (!!saved || index === 0),
      exclude: r.exclude,
      free: member.free ?? r.free,
      music: member.music ?? r.music,
      focus: member.focus ?? r.focus,
    }
    const hero = prepareHero(current, options, !saved && (index !== 0 || member.job !== b.job))
    actor = makeAdvisor(hero, options)
    actors.set(member, actor)
    return actor
  }
  const best: PartyPlan[] = []
  let compared = 0
  for (const [i, extra] of teams.entries()) {
    if (i) yield { done: i, total: teams.length }
    const all: Member[] = [...members, ...extra]
    const roster = providers(all)
    const pool = supportPool(roster) ?? {}
    const seats = all.map((member, i): Seat => {
      const actor = create(member, i)
      return {
        actor,
        member,
        picks: [],
        single: [],
        score: 0,
        remaining: { ...actor.available },
        weight: i < members.length ? (member.weight ?? 1) : 0.3 / extra.length,
      }
    })
    const required = planCasts(seats, pool, r)
    if (!required) continue
    compared++
    // Rank alternatives on the same original players. Counting extra players'
    // own stats here would reward a redundant support just for taking a slot.
    const score = seats.slice(0, members.length).reduce((sum, s) => sum + s.weight * s.score, 0)
    if (best.length >= 3 && best[2].score > score + 1e-7) continue
    const result = assemble(seats, required, extra, roster, pool, score)
    best.push(result)
    best.sort((a, b) =>
      Math.abs(b.score - a.score) < 1e-7 ? a.extra.length - b.extra.length : b.score - a.score,
    )
    best.splice(3)
  }
  if (!best.length)
    throw new Error(
      'Не виходить дати обов’язкові бафи всім учасникам. Перевір професії, рівні та вільні місця.',
    )
  return { compared, variants: best }
}

export function splitCasts(plan: PartyPlan, index: number) {
  const shared = new Set(plan.common.map((c) => c.id))
  return plan.characters[index].result.priorities.filter((p) => !shared.has(p.id))
}
