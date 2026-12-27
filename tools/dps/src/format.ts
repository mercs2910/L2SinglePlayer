import { db, operations, type Build } from './engine.ts'

export const fmt = (value: number, digits = 0) =>
  value.toLocaleString('uk-UA', { maximumFractionDigits: digits })
export const signed = (value: number, digits = 1) => (value > 0 ? '+' : '') + fmt(value, digits)
export const profession = (job: number) => db.classes[db.classes[job].parent].name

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
  reflectDam: 'Відбиття шкоди',
  absorbDam: 'Вампіризм',
  healEffect: 'Ефект лікування',
  cancelVuln: 'Вразливість до зняття бафів',
  debuffVuln: 'Вразливість до дебафів',
  magicalMpConsumeRate: 'Витрати MP на магію',
  physicalMpConsumeRate: 'Витрати MP на фіз. уміння',
  pReuse: 'Відкат фіз. умінь',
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
const percentStats = new Set(['hpPercent', 'absorbDam', 'reflectDam'])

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
      return (names[stat] ?? stat) + ' ' + v
    })
    .join(' · ')
}
