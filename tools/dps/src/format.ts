import { db, operations, lineage, actualClass, type Supporter, type Build } from './engine.ts'

export const fmt = (value: number, digits = 0) =>
  value.toLocaleString('uk-UA', { maximumFractionDigits: digits })
export const signed = (value: number, digits = 1) => (value > 0 ? '+' : '') + fmt(value, digits)
export const profession = (job: number) => db.classes[lineage(job)[2] ?? job].name
export const currentProfession = (member: Supporter) => db.classes[actualClass(member)].name
export const memberText = (member: Supporter) => currentProfession(member) + ' ' + member.level
export function numberedProfession(member: Supporter, index: number, players: Supporter[]) {
  const job = actualClass(member)
  const repeated = players.some((m, i) => i !== index && actualClass(m) === job)
  return (repeated ? index + 1 + '. ' : '') + db.classes[job].name
}
export function casterName(job: number, roster: Supporter[]) {
  const member = roster.find((m) => m.job === job)
  return member ? currentProfession(member) : profession(job)
}
export function removeInstruction(b: Build, id: number, rank: number) {
  const penalties = operations(b, id, rank, 'details')
    .filter(({ stat, op, value }) => (stat === 'pDef' || stat === 'mDef') && op === 'mul' && value < 1)
    .sort((a, b) => Number(b.stat === 'pDef') - Number(a.stat === 'pDef'))
    .map(
      ({ stat, value }) =>
        '−' + fmt(100 * (1 - value), 1) + '% ' + (stat === 'pDef' ? 'P.Def' : 'M.Def'),
    )
  return (
    'зняти ' +
    db.effects[id].name +
    ' ' +
    rank +
    (penalties.length ? ', щоб уникнути штрафів ' + penalties.join(' та ') : '')
  )
}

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
  reflectDam: 'Відбиття ближніх ударів',
  allDamage: 'Відбиття всієї вхідної шкоди',
  instantHeal: 'Разове лікування від макс. HP',
  healPerSecond: 'HP щосекунди',
  manaBurn: 'Опір спалюванню мани',
  absorbDam: 'Вампіризм у ближньому бою',
  healEffect: 'Ефект лікування',
  cancelVuln: 'Вразливість до зняття бафів',
  debuffVuln: 'Вразливість до дебафів',
  magicalMpConsumeRate: 'Витрати MP на магію',
  physicalMpConsumeRate: 'Витрати MP на фіз. уміння',
  pReuse: 'Відкат фіз. умінь',
  dReuse: 'Відкат ритмів',
  danceMpConsumeRate: 'Витрати MP на ритми',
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
const percentStats = new Set([
  'hpPercent',
  'absorbDam',
  'reflectDam',
  'allDamage',
  'instantHeal',
  'manaBurn',
])

export function effectNote(id: number, rank: number) {
  const e = db.effects[id]
  const time = e.duration ? (e.duration < 120 ? e.duration + ' с' : e.duration / 60 + ' хв') : ''
  if (e.tank) {
    const { job, levels, reuse, cost, power } = e.tank
    const n = rank - 1
    return [
      db.classes[job].name + ' від ' + levels[n] + ' рів.',
      time,
      'відкат ' + reuse[n] + ' с',
      (cost[n] ?? cost[0]) + (power ? ' MP' : ' HP'),
      power && 'Сила удару ' + power[n] + '. Разовий удар не входить до DPS.',
      e.mods.some(([stat]) => stat === 'critRate') &&
        'Рейтинг кріта для меча й кинджала, сила кріта для дробильної зброї й кастетів.',
    ]
      .filter(Boolean)
      .join(' · ')
  }
  if (!e.mp) return ''
  const music = e.category === 'music'
  const target = music ? '' : e.clan ? 'На групу й клан' : e.party ? 'На групу' : 'На одного'
  const price = (music ? 'Базово ' : '') + e.mp[rank - 1] + ' MP'
  const note =
    e.group === 'SONG_OF_ELEMENTAL'
      ? 'Відкат 180 с. Один стихійний ритм на групу. Зникає при виході. Після вступу зачекай 30 с.'
      : e.pair?.note || (music && e.pair?.replaces.map((i) => db.effects[i].name).join(' + '))
  return [target, time, price, note].filter(Boolean).join(' · ')
}

export function description(b: Build, id: number, rank: number) {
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
      if (stat === 'critRate' && op === 'add') return 'Рейтинг кріта ' + v
      if (db.effects[id].pair && (stat === 'cancel' || stat.endsWith('Res')))
        return names[stat] + ' ' + v + '%'
      if (stat === 'debuffVuln' && db.effects[id].tank)
        return 'Опір дебафам ' + signed(op === 'sub' ? value : -value) + '%'
      return (names[stat] ?? stat) + ' ' + v
    })
    .join(' · ')
}
