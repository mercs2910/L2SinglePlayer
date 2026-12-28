import {
  db,
  supportJobs,
  supportPool,
  trainingOf,
  learned,
  overlaps,
  removableBerserker,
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
import { currentProfession, casterName } from './format.ts'

const { effects } = db
export const maxParty = 9
export type CharacterPlan = { member: Member; role: Role; result: Recommendation }
export type SharedCast = {
  id: number
  rank: number
  source: string
  gain: number
  dpsGain?: number
  // One-based positions, matching the numbered party and the CLI report.
  removeFrom?: number[]
}
export type PartyActions = { shared: number; individual: number; removals: number; total: number }
export type PartyPlan = {
  characters: CharacterPlan[]
  common: SharedCast[]
  extra: Supporter[]
  score: number
  fighterDamage?: number
  actions?: PartyActions
  notes: string[]
}
export type PartyAdvice = { compared: number; variants: PartyPlan[] }
type Slot = Candidate['slot']
// With the damage goal, compare real DPS first and use role preferences
// only to break ties. No conversion factor between points and DPS.
type Score = { dps: number; points: number }
const zero: Score = { dps: 0, points: 0 }
const plus = (a: Score, b: Score): Score => ({ dps: a.dps + b.dps, points: a.points + b.points })
const minus = (a: Score, b: Score): Score => ({ dps: a.dps - b.dps, points: a.points - b.points })
function compare(a: Score, b: Score) {
  const dps = a.dps - b.dps
  return Math.abs(dps) > 1e-7 ? dps : Math.abs(a.points - b.points) > 1e-7 ? a.points - b.points : 0
}
export const isFighter = (role: Role) => role === 'damage' || role === 'sustain'
// A removed buff still takes a slot when it first lands. Keep the cast in
// the plan until all group spells have been allocated, but never score it.
type Cast = Candidate & { remove?: boolean }
type Seat = {
  actor: Actor
  member: Member
  weight: number
  picks: Cast[]
  remaining: Actor['available']
  single: Candidate[]
  score: Score
  maximize: boolean
}

const massSpells = new Map(
  db.support.filter((id) => effects[id].massOf).map((id) => [effects[id].massOf!, id]),
)
function providers(members: Supporter[]) {
  const available = new Map<number, Supporter>()
  const trained: Supporter[] = []
  for (const member of members) {
    const { job, level } = member
    if (!supportJobs.includes(job)) continue
    const training = trainingOf(member)
    // Two live casters of one profession can know different spells.
    if (training) trained.push({ job, level, training })
    else if (level > (available.get(job)?.level ?? 0)) available.set(job, { job, level })
  }
  return [...available.values(), ...trained]
}

function accepts(seat: Seat, p: Candidate) {
  return seat.remaining[p.slot] > 0 && !seat.picks.some((other) => overlaps(p.id, other.id))
}
function retained(picks: Cast[]) {
  return picks.some((p) => p.remove) ? picks.filter((p) => !p.remove) : picks
}
function evaluate(seat: Seat, picks: Cast[]): Score {
  const value = seat.actor.value(retained(picks))
  return {
    dps: seat.maximize ? value.average - seat.actor.baseAverage : 0,
    points: seat.weight * value.partyScore,
  }
}
const total = (seats: Seat[]) => seats.reduce((sum, s) => plus(sum, s.score), zero)
function include(seat: Seat, p: Cast) {
  seat.picks.push(p)
  seat.remaining[p.slot]--
  seat.score = evaluate(seat, seat.picks)
}
function gain(seat: Seat, p: Candidate) {
  return minus(evaluate(seat, [...seat.picks, p]), seat.score)
}

// The only routine correction in this party: tanks remove the defence
// penalty from group Berserker. Everyone keeps the same songs and dances.
function tankDropsBerserker(s: Seat, p: Candidate) {
  return s.actor.role === 'tank' && removableBerserker(effects[p.id])
}
function groupCast(seats: Seat[], ps: Candidate[]) {
  let score = zero
  const picks: Cast[] = ps.map((p, i) => {
    if (tankDropsBerserker(seats[i], p)) return { ...p, remove: true }
    score = plus(score, gain(seats[i], p))
    return p
  })
  return { picks, score }
}

function effort(picks: (Cast | undefined)[]) {
  const active = picks.filter((p): p is Cast => !!p)
  const removals = active.filter((p) => p.remove).length
  const casts = active.some((p) => effects[p.id].party) ? 1 : active.length
  return { total: casts + removals, removals }
}
function simpler(a: (Cast | undefined)[], b: (Cast | undefined)[]) {
  const x = effort(a),
    y = effort(b)
  return x.total < y.total || (x.total === y.total && x.removals < y.removals)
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
    const oldScore = total(seats)
    for (const [i, s] of seats.entries()) {
      const p = old[i]
      if (!p) continue
      s.picks.splice(s.picks.indexOf(p), 1)
      s.remaining[p.slot]++
      s.score = evaluate(s, s.picks)
    }
    const base = total(seats)
    let top = zero
    let next: (Cast | undefined)[] = seats.map((s) => {
      let value = zero,
        result: Candidate | undefined
      for (const p of s.single) {
        if (!family(p) || !accepts(s, p)) continue
        const n = gain(s, p)
        if (compare(n, value) > 0) {
          value = n
          result = p
        }
      }
      top = plus(top, value)
      return result
    })
    for (const ps of group) {
      if (!family(ps[0]) || !seats.every((s, i) => accepts(s, ps[i]))) continue
      const group = groupCast(seats, ps)
      const diff = compare(group.score, top)
      if (diff > 0 || (diff === 0 && simpler(group.picks, next))) {
        top = group.score
        next = group.picks
      }
    }
    const diff = compare(plus(top, base), oldScore)
    const winner = diff > 0 || (diff === 0 && simpler(next, old)) ? next : old
    for (const [i, p] of winner.entries()) if (p) include(seats[i], p)
  }
}

// Compare the actual number of commands. Harmless effects can stay in unused
// slots, but a cast may never displace a member's higher-priority choice.
function combineSingles(seats: Seat[], pool: SupportPool, required: Set<number>) {
  const ids = new Set(seats.flatMap((s) => s.picks.map((p) => p.id)))
  const moves = []
  for (const id of ids) {
    const mass = massSpells.get(id)
    if (!mass || !pool[mass]) continue
    const rank = pool[mass].max
    const old = seats.map((s) => s.picks.find((p) => p.id === id))
    const count = old.filter(Boolean).length
    if (count < 2 || old.some((p) => p && p.rank !== rank)) continue
    const berserker = effects[mass].group === 'BERSERKER'
    const picks = seats.map((s, i): Cast | undefined => {
      const p = s.actor.choice(mass, rank)
      if (!p) return
      if (old[i]) return p
      if (!accepts(s, p)) return
      if (tankDropsBerserker(s, p)) return { ...p, remove: true }
      if (berserker && s.actor.role !== 'tank') return p
      if (compare(gain(s, p), zero) >= 0) return p
    })
    if (!picks.every((p): p is Cast => !!p)) continue
    const { total, removals } = effort(picks)
    // One group cast plus one tank click is preferable to two separate
    // targets. Do not add a mass cast for a lone damage dealer.
    if (count > total || (berserker && count === total))
      moves.push({ id, mass, old, picks, saved: count - total, removals })
  }
  // When several mass buffs compete for the same spare slot, use the one
  // saving more clicks first. At equal cost avoid manual removals.
  moves.sort((a, b) => b.saved - a.saved || a.removals - b.removals)
  for (const { id, mass, old, picks } of moves) {
    if (!seats.every((s, i) => old[i] || accepts(s, picks[i]))) continue
    seats.forEach((s, i) => {
      if (old[i]) {
        s.picks[s.picks.indexOf(old[i])] = picks[i]
        s.score = evaluate(s, s.picks)
      } else include(s, picks[i])
    })
    if (required.delete(id)) required.add(mass)
  }
}

// The player first receives every group buff, removes the ones marked in
// the plan, then has space for personal casts. Never free a dance slot.
function fillAfterRemoval(seats: Seat[]) {
  for (const s of seats) {
    const freed = s.picks.filter((p) => p.remove && p.slot === 'normal').length
    if (!freed) continue
    s.remaining.normal += freed
    while (s.remaining.normal > 0) {
      let best: Candidate | undefined,
        merit = zero
      for (const p of s.single) {
        if (p.slot !== 'normal' || !accepts(s, p)) continue
        const delta = gain(s, p)
        if (compare(delta, merit) > 0) {
          best = p
          merit = delta
        }
      }
      if (!best) break
      include(s, best)
    }
  }
}

// Compare one cast affecting every member with the best individual use of
// the same slot on each member. A party-only spell never becomes a single.
function planCasts(seats: Seat[], pool: SupportPool, request: Request) {
  const ids = availableIds(pool)
  // An explicitly requested Berserker is a mandatory cast, not a demand
  // to keep the defence penalty on tanks after it lands.
  for (const id of request.require ?? []) {
    const mass = massSpells.get(id) ?? id
    if (effects[id].group === 'BERSERKER' && pool[mass] && !ids.includes(mass)) ids.push(mass)
  }
  const group: Candidate[][] = []
  for (const id of ids) {
    if (!effects[id].party) continue
    const ps = seats.map((s) => s.actor.choice(id, pool[id].max))
    if (ps.every((p) => p !== null)) group.push(ps)
  }
  const individual = ids.filter((id) => !effects[id].party)
  // PARTY_OTHER cannot target its caster. Two casters can cover each
  // other, even when they have the same profession.
  function canReceive(seat: Seat, id: number) {
    return !effects[id].other || seats.some((s) => s !== seat && learned(s.actor.hero, 'gives')[id])
  }
  for (const seat of seats)
    seat.single = seat.actor
      .options(pool, individual)
      .filter(
        (p) =>
          canReceive(seat, p.id) && (seat.actor.role !== 'tank' || effects[p.id].group !== 'BERSERKER'),
      )
  const required = new Set<number>()
  // "Keep active" may start with music on only one saved character. Bring
  // everyone to that rank, or reject the lineup if no bard or slot allows it.
  for (const seat of seats)
    for (const id of seat.actor.locked) {
      if (effects[id].category !== 'music' || required.has(id)) continue
      const rank = seat.actor.original.buffs[id]
      for (const other of seats) {
        if (other.actor.original.buffs[id] === rank) continue
        if (pool[id]?.max !== rank) return
        const p = other.actor.choice(id, rank)
        if (!p || !accepts(other, p)) return
        include(other, p)
      }
      required.add(id)
    }
  for (const id of request.require ?? []) {
    if (required.has(id)) continue
    const cast =
      id === 1062
        ? group
            .filter((ps) => matches(ps[0].id, id))
            .sort(
              (a, b) =>
                b[0].rank - a[0].rank || compare(groupCast(seats, b).score, groupCast(seats, a).score),
            )[0]
        : (group.find((ps) => ps[0].id === id) ??
          group.find((ps) => effects[ps[0].id].massOf === id) ??
          group.find((ps) => matches(ps[0].id, id)))
    if (cast) {
      if (required.has(cast[0].id)) continue
      if (!seats.every((s, i) => accepts(s, cast[i]))) return
      const { picks } = groupCast(seats, cast)
      seats.forEach((s, i) => include(s, picks[i]))
      required.add(cast[0].id)
    } else {
      if (effects[id].other && (!pool[id] || seats.length < 2)) return
      for (const seat of seats) {
        if (!canReceive(seat, id)) continue
        if (effects[id].group === 'BERSERKER' && seat.actor.role === 'tank') continue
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
      let singleGain = zero
      const best = seats.map((s) => {
        let chosen: Candidate | undefined,
          merit = zero
        if (!s.remaining[slot]) return
        for (const p of s.single) {
          if (p.slot !== slot || !accepts(s, p)) continue
          const delta = gain(s, p)
          if (compare(delta, merit) > 0) {
            merit = delta
            chosen = p
          }
        }
        if (chosen) singleGain = plus(singleGain, merit)
        return chosen
      })
      let together: Cast[] | undefined
      let max = singleGain
      for (const ps of group) {
        if (ps[0].slot !== slot || !seats.every((s, i) => accepts(s, ps[i]))) continue
        const group = groupCast(seats, ps)
        if (compare(group.score, max) > 0) {
          max = group.score
          together = group.picks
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
  combineSingles(seats, pool, required)
  fillAfterRemoval(seats)
  return required
}

function assemble(
  seats: Seat[],
  required: Set<number>,
  extra: Supporter[],
  roster: Supporter[],
  pool: SupportPool,
  score: number,
  fighterDamage?: number,
): PartyPlan {
  const characters = seats.map(({ actor, picks, member }) => ({
    member,
    role: actor.role,
    result: actor.finish(retained(picks), required, pool, roster, true),
  }))
  const shared = new Map<number, Cast>()
  for (const seat of seats) for (const p of seat.picks) if (effects[p.id].party) shared.set(p.id, p)
  const common = [...shared.values()]
    .map(({ id, rank }) => {
      let lost = zero
      for (const s of seats)
        lost = plus(
          lost,
          minus(
            s.score,
            evaluate(
              s,
              s.picks.filter((p) => p.id !== id),
            ),
          ),
        )
      const source = Object.entries(pool[id].sources)
        .filter(([, r]) => r >= rank)
        .map(([job]) => casterName(+job, roster))
        .join(' / ')
      const removeFrom = seats.flatMap((s, i) =>
        s.picks.some((p) => p.id === id && p.remove) ? [i + 1] : [],
      )
      return {
        id,
        rank,
        source,
        gain: lost.points,
        dpsGain: lost.dps,
        ...(removeFrom.length ? { removeFrom } : {}),
      }
    })
    .sort(
      (a, b) =>
        Number(required.has(b.id)) - Number(required.has(a.id)) ||
        b.dpsGain - a.dpsGain ||
        b.gain - a.gain,
    )
  const notes = [...new Set(characters.flatMap((c) => c.result.notes))]
  if (!common.length)
    notes.push(
      'Немає спільного бафа, який ця група може накласти на всіх з урахуванням місць та обмежень.',
    )
  if (characters.some((c) => c.member.weight && c.member.weight > 1))
    notes.push(
      fighterDamage !== undefined
        ? 'За однакового DPS враховано пріоритети учасників.'
        : 'Під час вибору спільних ефектів враховано підвищений пріоритет позначених учасників.',
    )
  const individual = seats.reduce((n, s) => n + s.picks.filter((p) => !effects[p.id].party).length, 0)
  const removals = common.reduce((n, c) => n + (c.removeFrom?.length ?? 0), 0)
  const actions = {
    shared: common.length,
    individual,
    removals,
    total: common.length + individual + removals,
  }
  return { characters, common, extra, score, fighterDamage, notes, actions }
}

function order(
  a: Pick<PartyPlan, 'score' | 'fighterDamage'>,
  b: Pick<PartyPlan, 'score' | 'fighterDamage'>,
) {
  return compare(
    { dps: b.fighterDamage ?? 0, points: b.score },
    { dps: a.fighterDamage ?? 0, points: a.score },
  )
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
  const maximize = r.goal === 'dps'
  if (maximize && !members.some((m) => isFighter(m.role ?? roleFor(m.job))))
    throw new Error('Для максимуму DPS вибери хоча б одному учаснику роль «Шкода» або «Виживання».')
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
          currentProfession(member) +
          ' разом із дебафами цілі понад чотири ефекти. Перевір набір і ціль.',
      )
    const current = {
      ...(own ?? b),
      target: b.target,
      custom: b.custom,
      targetLowHp: !!b.targetLowHp,
      night: b.night,
      debuffs,
    }
    const options: Request = {
      ...member,
      role: member.role ?? roleFor(member.job),
      self: r.self,
      keep: !!r.keep && (!!saved || index === 0),
      exclude: r.exclude,
      require: r.require,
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
    const roster = providers(all.map((m, i) => create(m, i).hero))
    const pool = supportPool(roster) ?? {}
    const seats = all.map((member, i): Seat => {
      const actor = create(member, i)
      return {
        actor,
        member,
        picks: [],
        single: [],
        score: zero,
        maximize: maximize && i < members.length && isFighter(actor.role),
        remaining: { ...actor.available },
        weight: i < members.length ? (member.weight ?? 1) : 0.3 / extra.length,
      }
    })
    const required = planCasts(seats, pool, r)
    if (!required) continue
    compared++
    // Rank alternatives on the same original players. Counting extra players'
    // own stats here would reward a redundant support just for taking a slot.
    const score = total(seats.slice(0, members.length)).points
    const fighterDamage = maximize
      ? seats.reduce((n, s) => n + (s.maximize ? s.score.dps + s.actor.baseAverage : 0), 0)
      : undefined
    if (best.length >= 3 && order(best[2], { score, fighterDamage }) < 0) continue
    const result = assemble(seats, required, extra, roster, pool, score, fighterDamage)
    best.push(result)
    best.sort(
      (a, b) =>
        order(a, b) ||
        a.actions!.total - b.actions!.total ||
        a.actions!.removals - b.actions!.removals ||
        a.extra.length - b.extra.length,
    )
    best.splice(3)
  }
  if (!best.length)
    throw new Error(
      'Не виходить дати обов’язкові бафи й однакову музику всім учасникам. Перевір рівні, вільні місця та збережені ефекти.',
    )
  return { compared, variants: best }
}

export function splitCasts(plan: PartyPlan, index: number) {
  const shared = new Set(plan.common.map((c) => c.id))
  return plan.characters[index].result.priorities.filter((p) => !shared.has(p.id))
}
