import { attackName, servitorOf, db, slots, type Build, type Supporter } from './engine.ts'
import { equipmentText } from './equipment.ts'
import { fmt, signed, memberText, currentProfession, removeInstruction, description } from './format.ts'
import { rosterText } from './sets.ts'
import {
  complete,
  soloSearch,
  type Search,
  focusNames,
  roleNames,
  type Role,
  type Request,
  type Priority,
} from './advisor.ts'
import { isFighter, partySearch, type PartyPlan, type PartyAdvice } from './party-advisor.ts'

export type Report = PartyAdvice & { party: boolean; conditions: string[] }
export { memberText }
export const roleHint: Record<Role, string> = {
  damage: 'Першими йдуть бафи з найбільшим внеском у середній DPS. Потім захист і підтримка.',
  tank: 'Важливі HP, CP, MP, захист, блок щитом та отримане лікування. За силу удару балів немає.',
  sustain:
    'Поєдную приріст шкоди з витривалістю та відновленням. Вампіризм враховую лише для ближнього бою.',
  healer: 'Пріоритет мають MP, швидкість магії, відкат, опір перериванню й захист.',
  support: 'Враховую запас і відновлення MP, захист, витрати на вміння та відкат ритмів у бардів.',
}
export function slotText(b: Build) {
  const s = slots(b)
  return (
    'Бафи ' +
    s.used +
    '/' +
    s.max +
    ' · Музика ' +
    s.music +
    '/' +
    db.limits.MaxDanceAmount +
    ' · Дебафи ' +
    s.debuffs +
    '/' +
    db.limits.MaxDebuffAmount
  )
}
export function battleText(b: Build) {
  return [
    // The gear of the owner gives a servitor nothing.
    ...(servitorOf(b) ? [] : [equipmentText(b)]),
    attackName(b),
    ...(b.spell === 11296 ? [b.targetLowHp ? 'HP цілі ≤30%' : 'HP цілі >30%'] : []),
    db.monsters[b.target]?.name ?? 'Власна ціль',
  ].join(' · ')
}
export function planFor(
  b: Build,
  roster: Supporter[],
  r: Request,
  equipment: (Build | undefined)[] = [],
): Report {
  return complete(planSearch(b, roster, r, equipment))
}
export function* planSearch(
  b: Build,
  roster: Supporter[],
  r: Request,
  equipment: (Build | undefined)[],
): Search<Report> {
  const conditions = [
    r.members ? (r.goal === 'dps' ? 'Максимум DPS бійців' : 'Баланс ролей') : '',
    r.focus?.length ? 'Пріоритети за порядком · ' + r.focus.map((k) => focusNames[k]).join(' → ') : '',
    r.mode === 'search'
      ? 'До ' + (r.limit ?? 4) + (r.members ? ' додаткових сапортів' : ' сапортів')
      : '',
    r.healer ? 'Один хіл' : '',
    r.buffer ? 'Один бафер' : '',
    r.free !== undefined ? 'Додати бафів до ' + r.free : '',
    r.music !== undefined ? 'Додати ритмів до ' + r.music : '',
    r.require?.length ? 'Обов’язково · ' + r.require.map((id) => db.effects[id].name).join(', ') : '',
    r.exclude?.length ? 'Виключено · ' + r.exclude.map((id) => db.effects[id].name).join(', ') : '',
    r.self ? 'З власними вміннями' : '',
  ].filter(Boolean)
  if (r.members) {
    const plan = yield* partySearch(b, r, equipment)
    if (equipment.length < r.members.length || equipment.some((s) => !s))
      conditions.push('Для нових учасників взято типове спорядження за рівнем.')
    return { ...plan, party: true, conditions }
  }
  const a = yield* soloSearch(b, roster, r)
  const variants = a.variants.map((result) => ({
    common: [],
    extra: result.roster,
    score: result.score,
    notes: [...a.notices, ...result.notes],
    characters: [{ member: { job: a.hero.job, level: a.hero.level }, role: a.role, result }],
  }))
  return { party: false, compared: a.compared, variants, conditions }
}
// Compare the same attackers in every lineup. Recruited healers and buffers
// should not earn a party additional DPS just by wearing a weapon.
export function fighterDps(plan: PartyPlan) {
  const fighters = plan.characters
    .slice(0, plan.characters.length - plan.extra.length)
    .filter(({ role }) => isFighter(role))
  if (!fighters.length) return
  const before = fighters.reduce((n, c) => n + c.result.baseAverage, 0)
  const after = fighters.reduce((n, c) => n + c.result.average, 0)
  return { count: fighters.length, before, after, gain: after - before }
}
export function fighterSummary(plan: PartyPlan) {
  const d = fighterDps(plan)
  return d
    ? 'DPS бійців (' +
        d.count +
        ') · ' +
        fmt(d.before, 1) +
        ' → ' +
        fmt(d.after, 1) +
        ' (' +
        signed(d.gain) +
        ')'
    : ''
}
export function variantText(plan: PartyPlan, party: boolean) {
  const { role, result } = plan.characters[0]
  const damage = party && fighterDps(plan)
  const main =
    !party && role === 'damage' ? fmt(result.average, 1) + ' DPS' : fmt(plan.score, 1) + ' балів'
  const rating =
    plan.fighterDamage !== undefined
      ? fmt(plan.fighterDamage, 1) + ' DPS бійців'
      : damage
        ? main + ' · ' + fmt(damage.after, 1) + ' DPS бійців'
        : main
  const group = !plan.extra.length ? 'Поточний склад' : rosterText(plan.extra)
  return { rating, group }
}
export function describePriority(p: Priority) {
  return db.effects[p.id].name + ' ' + p.rank + ' · ' + p.source + ' · ' + p.reason
}
export function actionSummary(plan: PartyPlan) {
  const a = plan.actions
  if (!a) return ''
  return (
    'Усього дій ' +
    a.total +
    ' · На всіх ' +
    a.shared +
    ' · Окремо ' +
    a.individual +
    ' · Зняття ' +
    a.removals
  )
}
export function removalLines(plan: PartyPlan, index?: number) {
  return plan.common.flatMap(({ id, rank, removeFrom = [] }) =>
    removeFrom
      .filter((n) => index === undefined || index === n - 1)
      .map((n) => {
        const { member, role, result } = plan.characters[n - 1]
        return (
          roleNames[role] +
          ' №' +
          n +
          ' (' +
          currentProfession(member) +
          ') · ' +
          removeInstruction(result.build, id, rank)
        )
      }),
  )
}
export function reportText(report: Report, index = 0, brief = false) {
  const plan = report.variants[index]
  const lines = [
    report.party
      ? 'Білд пачки · ' + plan.characters.length
      : 'Білд · ' + memberText(plan.characters[0].member),
    'Перевірено складів · ' + report.compared,
    ...report.conditions,
  ]
  if (report.variants.length > 1 || plan.extra.length) {
    for (const [n, v] of report.variants.entries()) {
      const { rating, group } = variantText(v, report.party)
      lines.push((index === n ? '✓ ' : '') + group + ' · ' + rating)
    }
  }
  const damage = report.party && fighterSummary(plan)
  if (damage) lines.push(damage)
  if (plan.actions) lines.push(actionSummary(plan))
  const shared = new Set(plan.common.map((p) => p.id))
  if (plan.common.length) {
    lines.push('', 'На всю пачку за пріоритетом')
    for (const [i, p] of plan.common.entries())
      lines.push(i + 1 + '. ' + db.effects[p.id].name + ' ' + p.rank + ' · ' + p.source)
    const removals = removalLines(plan)
    if (removals.length) lines.push('', 'Після групових бафів, перед персональними', ...removals)
  }
  for (const [n, { member, role, result }] of plan.characters.entries()) {
    lines.push(
      '',
      n +
        1 +
        '. ' +
        memberText(member) +
        ' · ' +
        roleNames[role] +
        ' · ' +
        fmt(result.average, 1) +
        ' DPS',
      battleText(result.build),
      slotText(result.build),
    )
    if (!report.party) lines.push(roleHint[role])
    const rows = result.priorities.filter((p) => !shared.has(p.id))
    if (report.party) {
      lines.push(
        'Головне · ' +
          result.priorities
            .slice(0, 4)
            .map((p) => db.effects[p.id].name)
            .join(', '),
      )
      lines.push(rows.length ? 'Окремо на персонажа' : 'Додаткові бафи не потрібні')
    }
    for (const [i, p] of rows.slice(0, brief ? 8 : undefined).entries())
      lines.push(i + 1 + '. ' + describePriority(p))
    if (brief && rows.length > 8) lines.push('Ще ' + (rows.length - 8) + ' у калькуляторі.')
  }
  lines.push(...plan.notes)
  if (plan.fighterDamage !== undefined)
    lines.push(
      'Першим іде найбільший сумарний DPS бійців. За однакової шкоди враховано потреби всієї пачки.',
    )
  else if (report.party || plan.characters[0].role !== 'damage')
    lines.push(
      'Бали відображають пріоритети ролей. Це оцінка для порівняння складів у цьому розрахунку.',
    )
  return lines.join('\n')
}
export function skillDetail(b: Build, id: number, rank: number) {
  return description(b, id, rank) || 'Не змінює характеристик за цих умов.'
}
