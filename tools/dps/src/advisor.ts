import {
  db,
  initial,
  learned,
  calculate,
  normalize,
  operations,
  overlaps,
  castFamily,
  hasShield,
  slots,
  orderedBuffs,
  supportPool,
  buffBlocker,
  takesNoSlot,
  uptimeFor,
  tankCycle,
  type Build,
  type Supporter,
  type SupportPool,
  bestServitor,
  casts,
  usable,
} from './engine.ts'
import { casterName, signed, description } from './format.ts'
import { equipmentAtLevel, exampleEquipment, sameEquipment } from './equipment.ts'

const { effects, limits } = db
export const healers = [97, 105, 112]
export const buffers = [116, 98, 115]
export const bards = [107, 100]
export const tanks = [90, 91, 99, 106]
export const regularParty = [...buffers, ...healers, ...bards, 96, 104, 117, 118]
export const roleNames = {
  damage: 'Шкода',
  tank: 'Танк',
  sustain: 'Виживання',
  healer: 'Лікування та MP',
  support: 'Підтримка',
}
export type Role = keyof typeof roleNames
export const focusNames = {
  hp: 'HP',
  cp: 'CP',
  mp: 'MP',
  casting: 'Швидкість магії',
  reuse: 'Відкат умінь',
  pdef: 'Фіз. захист',
  mdef: 'Маг. захист',
  shield: 'Щит',
  heal: 'Лікування',
  resist: 'Опір дебафам',
  vamp: 'Вампіризм',
  speed: 'Біг',
  fire: 'Вогонь',
  water: 'Вода',
  earth: 'Земля',
  wind: 'Вітер',
  dark: 'Темрява',
  holy: 'Святість',
}
export type Focus = keyof typeof focusNames
export type Member = Supporter & {
  role?: Role
  focus?: Focus[]
  free?: number
  music?: number
  weight?: number
}
export type Request = {
  members?: Member[]
  goal?: 'balanced' | 'dps'
  job?: number
  level?: number
  role?: Role
  mode?: 'fixed' | 'search'
  team?: Supporter[]
  candidates?: Supporter[]
  limit?: number
  supportLevel?: number
  healer?: boolean
  buffer?: boolean
  keep?: boolean
  self?: boolean
  free?: number
  music?: number
  focus?: Focus[]
  require?: number[]
  exclude?: number[]
}
export const roleFor = (id: number): Role =>
  tanks.includes(id)
    ? 'tank'
    : healers.includes(id)
      ? 'healer'
      : [...buffers, ...bards].includes(id)
        ? 'support'
        : 'damage'
export function prepareHero(b: Build, request: Request, example = false) {
  const { job = b.job, level = b.level } = request
  if (!example && job === b.job) return normalize({ ...b, level, ...equipmentAtLevel(b, level) })
  const equipment = exampleEquipment({ job, level })
  const hero = { ...initial, job, level }
  const spell = (
    { 94: 1230, 95: 1148, 103: 1235, 110: 1239, 97: 11220, 98: 11290, 105: 11220, 112: 11220 } as Record<
      number,
      number
    >
  )[job]
  // A summoner deals damage with the servitor. Any other role is about himself.
  const servitor =
    [96, 104, 111].includes(job) && (request.role ?? roleFor(job)) === 'damage' ? bestServitor(hero) : 0
  return normalize({
    ...initial,
    job,
    level,
    ...equipment,
    enchant: db.weapons[equipment.weapon].grade === 'NONE' ? 0 : initial.enchant,
    spell: spell ?? servitor,
    target: b.target,
    targetLowHp: !!b.targetLowHp,
    custom: b.custom,
    position: db.weapons[equipment.weapon].kind === 'DAGGER' ? 'back' : b.position,
    night: b.night,
    debuffs: b.debuffs,
    buffs: request.keep === false ? {} : b.buffs,
    buffOrder: request.keep === false ? [] : b.buffOrder,
  })
}

export function parties(r: Request, roster: Supporter[], members: Supporter[] = []) {
  const fixed = r.team ?? (r.mode === 'search' ? [] : roster)
  const find = r.mode ? r.mode === 'search' : !members.length && !fixed.length
  const limit = Math.min(r.limit ?? (find ? 4 : fixed.length), members.length ? 9 - members.length : 8)
  if (!find && !fixed.length && !members.length)
    throw new Error('Вибери сапортів або дозволь підібрати групу.')
  if (fixed.length > limit)
    throw new Error('Обов’язкових сапортів більше за ліміт. Зміни склад або кількість місць.')
  const allowed = r.candidates ?? regularParty.map((job) => ({ job, level: r.supportLevel ?? 80 }))
  const choices = allowed.filter((s) => ![...fixed, ...members].some((m) => m.job === s.job))
  const result: Supporter[][] = []
  function visit(party: Supporter[], start: number) {
    const all = [...members, ...party]
    if (
      all.length &&
      (!r.healer || all.filter((s) => healers.includes(s.job)).length === 1) &&
      (!r.buffer || all.filter((s) => buffers.includes(s.job)).length === 1)
    )
      result.push(party)
    if (!find || party.length >= limit) return
    for (let i = start; i < choices.length; i++) visit([...party, choices[i]], i + 1)
  }
  visit(fixed, 0)
  if (!result.length)
    throw new Error(
      'Не вдалося розмістити потрібних сапортів. Перевір ліміт, список професій та вимоги до хіла й бафера.',
    )
  return result
}

type Picked = {
  id: number
  rank: number
  utility: number
  attack: string
  uptime: number
  slot: 'normal' | 'music' | 'toggle'
  reasons: string[]
}
export type Priority = {
  id: number
  rank: number
  locked: boolean
  reason: string
  gain: number
  source: string
}
export type Recommendation = {
  build: Build
  roster: Supporter[]
  baseAverage: number
  dps: number
  average: number
  priorities: Priority[]
  score: number
  utility: number
  notes: string[]
}
export type Advice = {
  role: Role
  hero: Build
  original: Build
  compared: number
  variants: Recommendation[]
  notices: string[]
}

// Defensive priorities are a preference model, not simulated damage taken.
// Units are percentage points for multipliers. Flat CP, evasion and recovery
// are converted explicitly below. Only the real combat engine supplies DPS.
const preferences: Record<Role, Partial<Record<Focus, number>>> = {
  damage: {
    hp: 0.28,
    mp: 0.1,
    pdef: 0.22,
    mdef: 0.15,
    heal: 0.16,
    speed: 0.09,
    resist: 0.08,
    vamp: 0.5,
  },
  tank: {
    hp: 2,
    cp: 1.25,
    mp: 0.8,
    pdef: 2,
    mdef: 1.3,
    shield: 0.52,
    heal: 1.25,
    resist: 0.43,
    vamp: 1.3,
    speed: 0.18,
  },
  sustain: {
    hp: 1.4,
    mp: 0.75,
    pdef: 0.96,
    mdef: 0.83,
    heal: 0.72,
    resist: 0.29,
    vamp: 1.65,
    speed: 0.3,
  },
  support: {
    hp: 0.98,
    mp: 1.5,
    casting: 1.425,
    reuse: 0.825,
    pdef: 0.78,
    mdef: 0.78,
    heal: 0.42,
    resist: 0.38,
    speed: 0.36,
  },
  healer: {
    hp: 0.82,
    mp: 2,
    casting: 1.9,
    reuse: 1.1,
    pdef: 0.56,
    mdef: 0.7,
    heal: 0.45,
    resist: 0.4,
    speed: 0.24,
  },
}
function utilityOf(b: Build, id: number, rank: number, role: Role, focus: Focus[], uptime: number) {
  const weights = preferences[role]
  const caster = role === 'healer' || role === 'support'
  const gains = new Map<Focus, number>()
  const melee = !casts(b) && db.weapons[b.weapon].kind !== 'BOW'
  const shield = hasShield(b)
  function add(key: Focus, amount: number) {
    const n = focus.indexOf(key)
    const weight = (weights[key] ?? 0) + (n < 0 ? 0 : 3 / (1 + n * 0.35))
    gains.set(key, (gains.get(key) ?? 0) + amount * weight * uptime)
  }
  for (const { stat, op, value } of [
    ...operations(b, id, rank, 'details'),
    ...operations(b, id, rank),
  ]) {
    const n = op === 'mul' ? (value - 1) * 100 : op === 'sub' ? -value : value
    switch (stat) {
      case 'pDef':
        add('pdef', op === 'mul' ? n : n / 10)
        break
      case 'mDef':
        add('mdef', op === 'mul' ? n : n / 10)
        break
      case 'defCritDamage':
        add('pdef', -n * 0.45)
        break
      case 'rEvas':
        add('pdef', n * 1.2)
        break
      case 'maxHp':
      case 'hpPercent':
        add('hp', n)
        break
      case 'regHp':
        add('hp', n * 0.22)
        break
      case 'maxCp':
        add('cp', op === 'mul' ? n : n / 25)
        break
      case 'regCp':
        add('cp', n * 0.2)
        break
      case 'maxMp':
        add('mp', n)
        break
      case 'regMp':
        add('mp', n * 0.5)
        break
      case 'manaBurn':
        add('mp', n * 0.3)
        break
      case 'magicalMpConsumeRate':
        if (casts(b) || caster || role === 'tank') add('mp', -n * 0.7)
        break
      case 'physicalMpConsumeRate':
        if (!casts(b)) add('mp', -n * 0.28)
        break
      case 'danceMpConsumeRate':
        if (bards.includes(b.job)) add('mp', -n * 0.9)
        break
      case 'dReuse':
        if (bards.includes(b.job)) add('reuse', -n)
        break
      case 'sDef':
      case 'rShld':
        if (shield && (role === 'tank' || focus.includes('shield'))) add('shield', n * 0.5)
        break
      case 'healEffect':
        add('heal', n)
        break
      case 'healPerSecond':
        add('heal', n * 0.4)
        break
      case 'instantHeal':
        add('heal', n * 0.5)
        break
      case 'absorbDam':
        if (melee) add('vamp', n)
        break
      case 'runSpd':
        add('speed', n)
        break
      case 'debuffVuln':
      case 'cancelVuln':
        add('resist', -n * 0.7)
        break
      case 'SHOCK':
      case 'HOLD':
      case 'SLEEP':
      case 'DERANGEMENT':
        add('resist', n * 0.26)
        break
      case 'mAtkSpd':
        if (!bards.includes(b.job)) add('casting', n)
        break
      case 'mReuse':
        add('reuse', -n)
        break
      case 'cancel':
        if (caster || casts(b)) add('resist', -n * 0.35)
        break
      default:
        if (stat.endsWith('Res') && stat.slice(0, -3) in focusNames) {
          add(stat.slice(0, -3) as Focus, n)
          add('resist', n * 0.08)
        }
    }
  }
  const all = [...gains.entries()].sort((a, b) => b[1] - a[1])
  const reasons = all.filter(([, v]) => v > 0.001).map(([key]) => focusNames[key])
  return { utility: all.reduce((sum, [, v]) => sum + v, 0), reasons }
}

function sourceName(id: number, pool: SupportPool, hero: Build, team: Supporter[]) {
  if (effects[id].category === 'self') return 'Своє'
  const item = pool[id]
  if (!item) return 'Вже активний'
  const names = Object.keys(item.sources)
    .map(Number)
    .filter((job) => item.sources[job] >= item.max)
  return names
    .map((job) =>
      !effects[id].other && job === hero.job && learned(hero, 'gives')[id] >= item.max
        ? 'Своє'
        : casterName(job, team),
    )
    .join(' / ')
}
const greater = (a: { score: number; utility: number }, b: { score: number; utility: number }) =>
  a.score - b.score > 1e-7 || (Math.abs(a.score - b.score) <= 1e-7 && a.utility - b.utility > 1e-7)

function matches(id: number, old: number) {
  const e = effects[id]
  const base = effects[old].massOf ?? old
  // Single and mass forms, the actual upgrades of a shortcut, and the two
  // equivalent chants. Do not conflate different prophecies.
  return castFamily(id) === castFamily(old) || effects[e.massOf ?? id].pair?.replaces.includes(base)
}
function availableIds(pool: SupportPool) {
  return Object.keys(pool)
    .map(Number)
    .filter((id) => db.support.includes(id) && (!effects[id].massOf || !pool[effects[id].massOf!]))
}
export function makeAdvisor(hero: Build, r: Request) {
  const role = r.role ?? roleFor(hero.job),
    focus = r.focus ?? []
  const original = r.keep === false ? { ...hero, buffs: {}, buffOrder: [] } : hero
  const locked = orderedBuffs(original),
    space = slots(original)
  const available = {
    normal: Math.min(r.free ?? space.max, space.max - space.used),
    music: Math.min(r.music ?? limits.MaxDanceAmount, limits.MaxDanceAmount - space.music),
    toggle: Infinity,
  }
  const baseDps = calculate(original).dps
  const baseAverage = tankCycle(original, baseDps)?.average ?? baseDps
  const damageCache = new Map<string, number>([['', baseAverage]])
  const choices = new Map<number, Picked | null>()
  const signatures = new Map<string, string>()
  const ranks = learned(hero)
  const selfIds = Object.keys(ranks)
    .map(Number)
    .filter(
      (id) => effects[id]?.category === 'self' && (r.self || effects[id].servitor) && usable(hero, id),
    )
  if (r.exclude?.some((no) => locked.some((id) => matches(id, no))))
    throw new Error('Заборонений ефект уже активний. Зніми його або збери білд заново.')
  function choice(id: number, rank: number) {
    const key = id * 1000 + rank
    if (choices.has(key)) return choices.get(key)!
    const e = effects[id]
    if (
      locked.some((old) => overlaps(old, id)) ||
      (e.situational && !r.require?.some((wanted) => matches(id, wanted))) ||
      original.debuffs.some((d) => d.side === 'player' && overlaps(d.id, id)) ||
      r.exclude?.some((no) => matches(id, no)) ||
      !usable(hero, id) ||
      buffBlocker(original, id, rank)
    ) {
      choices.set(key, null)
      return null
    }
    const uptime = uptimeFor(id, rank)
    // Give equivalent attack modifiers a short shared key across all rosters.
    const mods = operations(hero, id, rank).filter((m) =>
      casts(hero)
        ? [
            'mAtk',
            'mAtkSpd',
            'mCritRate',
            'mCritPower',
            'mReuse',
            'castTime',
            'holyPower',
            'darkPower',
            'pveMagicalDmg',
          ].includes(m.stat)
        : ![
            'mAtk',
            'mAtkSpd',
            'mCritRate',
            'mCritPower',
            'mReuse',
            'castTime',
            'pveMagicalDmg',
          ].includes(m.stat),
    )
    let attack = ''
    if (mods.length) {
      const signature = JSON.stringify([mods, uptime])
      if (!signatures.has(signature)) signatures.set(signature, String.fromCharCode(signatures.size + 1))
      attack = signatures.get(signature)!
    }
    const p: Picked = {
      id,
      rank,
      uptime,
      slot: takesNoSlot(e) ? 'toggle' : e.category === 'music' ? 'music' : 'normal',
      attack,
      ...utilityOf(hero, id, rank, role, focus, uptime),
    }
    choices.set(key, p)
    return p
  }
  function makeBuild(picks: Picked[]): Build {
    const buffs = { ...original.buffs },
      buffOrder = [...locked]
    for (const p of picks) {
      buffs[p.id] = p.rank
      buffOrder.push(p.id)
    }
    return { ...original, buffs, buffOrder }
  }
  function value(picks: Picked[]) {
    const attacks: string[] = []
    let utility = 0
    for (const p of picks) {
      if (p.attack) attacks.push(p.attack)
      utility += p.utility
    }
    const key = attacks.sort().join('')
    let average = damageCache.get(key)
    if (average === undefined) {
      const build = makeBuild(picks.filter((p) => p.attack))
      const dps = calculate(build).dps
      average = tankCycle(build, dps)?.average ?? dps
      damageCache.set(key, average)
    }
    const ratio = Math.max(average, 0.01) / Math.max(baseAverage, 0.01)
    // A 10% gain should matter equally to a dagger and a bow in a mixed party.
    const relative = 100 * Math.log(ratio)
    const score = role === 'damage' ? average : utility + (role === 'sustain' ? 0.7 * relative : 0)
    const partyScore =
      role === 'damage'
        ? relative + utility * 0.16
        : role === 'sustain'
          ? score * 0.74
          : utility * (role === 'tank' ? 0.42 : 0.59)
    return { score, utility, average, partyScore }
  }
  function options(pool: SupportPool, ids: number[]) {
    const picks: Picked[] = []
    for (const id of [...ids, ...selfIds]) {
      const p = choice(id, pool[id]?.max ?? ranks[id])
      if (p && available[p.slot]) picks.push(p)
    }
    return picks
  }
  function finish(
    picked: Picked[],
    forced: Set<number>,
    pool: SupportPool,
    team: Supporter[],
    party = false,
  ): Recommendation {
    const evaluated = value(picked)
    const ranked = picked.map((p, index) => {
      const without = value(picked.filter((q) => q !== p))
      return {
        p,
        index,
        gain: evaluated.average - without.average,
        importance: evaluated.score - without.score,
        needed: forced.has(p.id),
      }
    })
    ranked.sort(
      (a, b) =>
        Number(b.needed) - Number(a.needed) ||
        (a.needed
          ? a.index - b.index
          : b.importance - a.importance || b.p.utility - a.p.utility || a.index - b.index),
    )
    const build = makeBuild(ranked.map((x) => x.p))
    const priorities: Priority[] = locked.map((id) => ({
      id,
      rank: build.buffs[id],
      locked: true,
      reason: 'Залишено за твоїм вибором',
      gain: 0,
      source:
        effects[id].category === 'self'
          ? 'Своє'
          : (pool[id]?.max ?? 0) < build.buffs[id]
            ? 'Поза складом'
            : sourceName(id, pool, hero, team),
    }))
    for (const { p, gain, needed } of ranked) {
      const reasons = p.reasons.slice(0, 3).join(' · ')
      const benefit =
        role === 'damage' && gain > 0.049
          ? signed(gain) + ' DPS' + (p.uptime < 1 ? ' у середньому' : '')
          : reasons ||
            (party && effects[p.id].party ? 'Для інших учасників' : description(hero, p.id, p.rank))
      priorities.push({
        id: p.id,
        rank: p.rank,
        locked: needed,
        reason: (needed ? 'Обов’язково · ' : '') + benefit,
        gain,
        source: sourceName(p.id, pool, hero, team),
      })
    }
    const notes: string[] = []
    if (
      Object.entries(pool).some(
        ([id, item]) => effects[+id].category === 'music' && item.sources[100] && item.sources[107],
      )
    )
      notes.push('СвС і БД знають спільні ритми. Кожен ритм врахований один раз.')
    if (picked.some((p) => p.uptime < 1 && p.id !== 11061))
      notes.push(
        'Короткі бафи враховано в середньому за базовий відкат. Фази їхньої дії вважаються незалежними.',
      )
    if (picked.some((p) => p.id === 11061))
      notes.push(
        'Один кидок монетки для всієї пачки. Показано атаку для орла і середній DPS за обома результатами 50/50.',
      )
    if (picked.some((p) => p.id === 313)) notes.push('Snipe передбачає стрільбу без руху.')
    if (priorities.some((p) => p.source === 'Поза складом'))
      notes.push(
        'Частина залишених бафів недоступна цій групі. Після завершення їх не буде кому оновити.',
      )
    if (!ranked.length) notes.push('Додавати нічого. Перевір рівні сапортів, зайняті місця та вимоги.')
    if (!party && role !== 'damage' && evaluated.average < baseAverage - 0.05)
      notes.push('Пріоритет захисту або підтримки знижує DPS.')
    return {
      build,
      roster: team,
      priorities,
      notes,
      baseAverage,
      dps: calculate(build).dps,
      ...evaluated,
    }
  }
  return { hero, role, original, locked, available, choice, options, value, finish, baseAverage }
}

export type Search<T> = Generator<{ done: number; total: number }, T>
export function complete<T>(search: Search<T>) {
  let step = search.next()
  while (!step.done) step = search.next()
  return step.value
}
export function advise(b: Build, roster: Supporter[], r: Request = {}): Advice {
  return complete(soloSearch(b, roster, r))
}

export function* soloSearch(b: Build, roster: Supporter[], r: Request): Search<Advice> {
  const hero = prepareHero(b, r)
  const actor = makeAdvisor(hero, r)
  const { role, original, locked, value, available } = actor
  const teams = parties(r, roster)
  const notices: string[] = []
  if (hero.job !== b.job || !sameEquipment(hero, b))
    notices.push('Взято приклад спорядження за професією та рівнем. Ціль та дебафи залишилися ті самі.')
  if (calculate(hero).penalty) notices.push('Спорядження вище за доступний ранг. Діє штраф.')
  if (locked.length) notices.push('Поточні ефекти залишаться першими. Їхні місця вже враховано.')
  if ([94, 95, 103, 110].includes(hero.job) && !hero.spell)
    notices.push('Вибрано автоатаку. Щоб оцінити магію, задай вивчене заклинання.')
  const results: {
    team: Supporter[]
    picks: Picked[]
    forced: Set<number>
    score: number
    utility: number
  }[] = []
  function optimize(team: Supporter[]) {
    const pool = supportPool(team, hero)!
    const all = actor.options(pool, availableIds(pool))
    const forced = new Set<number>(),
      picked: Picked[] = [],
      left = { ...available }
    for (const id of r.require ?? []) {
      if (locked.some((old) => matches(old, id))) continue
      // Use an actual replacement, including merged buffs learned at this level.
      // A generic Berserker request should not lock the Bishop's low rank
      // when the Warcryer or Overlord has a stronger chant.
      const exact = id === 1062 ? undefined : all.find((p) => p.id === id)
      const p =
        exact ??
        all
          .filter((p) => matches(p.id, id))
          .sort(
            (a, b) =>
              (id === 1062 ? b.rank - a.rank : 0) ||
              value([b]).score - value([a]).score ||
              b.utility - a.utility,
          )[0]
      if (!p) return
      if (forced.has(p.id)) continue
      if (!left[p.slot] || picked.some((q) => overlaps(q.id, p.id))) return
      forced.add(p.id)
      picked.push(p)
      left[p.slot]--
    }
    const candidates = all.filter(
      (p) =>
        !forced.has(p.id) && (p.utility > 0 || (p.attack && (role === 'damage' || role === 'sustain'))),
    )
    let current = value(picked)
    // Re-evaluate actual marginal contributions after every addition or swap.
    for (let pass = 0; pass <= candidates.length * 2; pass++) {
      let best = current,
        winner: Picked | undefined,
        remove: Picked | undefined
      for (const p of candidates) {
        if (!left[p.slot] || picked.some((q) => overlaps(q.id, p.id))) continue
        const trial = value([...picked, p])
        if (greater(trial, best)) {
          best = trial
          winner = p
        }
      }
      if (!winner) {
        for (const p of candidates) {
          if (picked.includes(p)) continue
          const conflicts = picked.filter((q) => overlaps(q.id, p.id))
          if (conflicts.length > 1) continue
          const replace = conflicts.length
            ? conflicts
            : left[p.slot]
              ? []
              : picked.filter((q) => q.slot === p.slot)
          for (const old of replace) {
            if (forced.has(old.id) || (old.slot !== p.slot && !left[p.slot])) continue
            const trial = value([...picked.filter((q) => q !== old), p])
            if (greater(trial, best)) {
              best = trial
              winner = p
              remove = old
            }
          }
        }
      }
      if (!winner) break
      if (remove) {
        picked.splice(picked.indexOf(remove), 1)
        left[remove.slot]++
      }
      picked.push(winner)
      left[winner.slot]--
      current = best
    }
    // Drop a redundant effect only after rechecking what remains. Removing
    // several capped effects at once could lower the final critical rate.
    for (const p of [...picked].reverse()) {
      if (forced.has(p.id)) continue
      const trial = value(picked.filter((q) => q !== p))
      if (!greater(current, trial)) {
        picked.splice(picked.indexOf(p), 1)
        current = trial
      }
    }
    results.push({ team, picks: picked, forced, ...current })
  }
  for (const [i, team] of teams.entries()) {
    optimize(team)
    if (i + 1 < teams.length) yield { done: i + 1, total: teams.length }
  }
  if (!results.length)
    throw new Error(
      'Жодна група не може дати всі обов’язкові бафи разом. Перевір рівні, сумісність та вільні місця.',
    )
  results.sort((a, b) => (greater(a, b) ? -1 : greater(b, a) ? 1 : a.team.length - b.team.length))
  // Surface a meaningful alternative (e.g. Prophet vs Warcryer), even if
  // several interchangeable lineups tie for first place.
  const top = results[0],
    variants = [top]
  const bufferOf = (v: typeof top) => v.team.find((s) => buffers.includes(s.job))?.job
  for (const alternative of results.slice(1)) {
    if (variants.length >= 3) break
    if (
      !variants.some(
        (v) =>
          (r.buffer || Math.abs(v.score - alternative.score) < 1e-7) &&
          bufferOf(v) === bufferOf(alternative),
      )
    )
      variants.push(alternative)
  }
  for (const alt of results) if (variants.length < 3 && !variants.includes(alt)) variants.push(alt)
  variants.sort((a, b) => results.indexOf(a) - results.indexOf(b))
  return {
    role,
    hero,
    original,
    notices,
    compared: teams.length,
    variants: variants.map((v) => actor.finish(v.picks, v.forced, supportPool(v.team, hero)!, v.team)),
  }
}

export type Actor = ReturnType<typeof makeAdvisor>
export type Candidate = Picked
export { availableIds, matches }
