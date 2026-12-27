import { casts, db, grades, initial, learned, hasShield, type Build, type Supporter } from './engine.ts'

// Columns match the server's Expertise skill (239), from NG through S.
// Pick ordinary player items explicitly. Ranking all item IDs by attack also
// finds event, temporary and hero weapons (e.g. the Kamex test bow, 1307).
const weapons = {
  bow: [273, 280, 286, 287, 8807, 7577],
  dagger: [219, 225, 228, 234, 8682, 6590],
  magic: [177, 187, 204, 210, 213, 6608],
  pole: [16, 297, 299, 97, 8683, 6370],
  sword: [68, 2499, 135, 79, 8678, 6582],
  greatsword: [5284, 70, 5286, 7883, 8679, 6607],
  fists: [257, 262, 266, 268, 8685, 6602],
  dual: [68, 2529, 2572, 2626, 8938, 6580],
  blunt: [87, 159, 2503, 175, 8680, 6365],
  hammer: [87, 7896, 7897, 7901, 8681, 6369],
}
// There is no NG heavy set or regular NG dual sword in this datapack.
const armor = {
  MAGIC: [2, 8, 14, 30, 44, 58],
  LIGHT: [1, 6, 15, 34, 49, 57],
  HEAVY: [1, 7, 23, 32, 40, 56],
}

export const expertise = (player: Supporter) => learned(player)[239] ?? 0
export const gradeName = (grade: string) => (grade === 'NONE' ? 'NG' : grade)

function professionWeapon(job: number): keyof typeof weapons {
  if ([92, 102, 109].includes(job)) return 'bow'
  if ([93, 101, 108, 117].includes(job)) return 'dagger'
  if ([94, 95, 96, 97, 98, 103, 104, 105, 110, 111, 112, 115, 116].includes(job)) return 'magic'
  if (job === 89) return 'pole'
  if (job === 113) return 'greatsword'
  if (job === 114) return 'fists'
  if (job === 88 || job === 107) return 'dual'
  if (job === 118) return 'blunt'
  return 'sword'
}

function professionArmor(kind: keyof typeof weapons): keyof typeof armor {
  if (kind === 'magic') return 'MAGIC'
  if (kind === 'bow' || kind === 'dagger' || kind === 'fists') return 'LIGHT'
  return 'HEAVY'
}

export function exampleEquipment(player: Supporter) {
  const grade = expertise(player)
  const kind = professionWeapon(player.job)
  return { weapon: weapons[kind][grade], armor: armor[professionArmor(kind)][grade] }
}

function weaponFamily(b: Build): keyof typeof weapons {
  const w = db.weapons[b.weapon]
  const preferred = professionWeapon(b.job)
  // Remember class-specific fallbacks such as a Falchion for a novice duelist.
  if (weapons[preferred].includes(w.id)) return preferred
  switch (w.kind) {
    case 'BOW':
      return 'bow'
    case 'DAGGER':
      return 'dagger'
    case 'POLE':
      return 'pole'
    case 'DUALFIST':
      return 'fists'
    case 'DUAL':
      return 'dual'
    case 'BLUNT':
      if (casts(b) || preferred === 'magic') return 'magic'
      return w.two ? 'hammer' : 'blunt'
    case 'SWORD':
      if (casts(b) || preferred === 'magic') return 'magic'
      return w.two ? 'greatsword' : 'sword'
    default:
      return preferred
  }
}

// Use the original loadout on every step so crossing several grades never
// loses a custom weapon, an enchantment or temporarily unavailable jewelry.
export function equipmentAtLevel(b: Build, level: number) {
  const { weapon, armor: set, enchant, jewelry } = b
  if (level === b.level) return { weapon, armor: set, enchant, jewelry }
  const from = expertise(b),
    to = expertise({ job: b.job, level })
  const change = (grade: string) => {
    const rank = grades.indexOf(grade)
    // Keep a deliberately lower-grade item if the character can still wear it.
    return rank > to || (rank === from && to > from)
  }
  const replaceWeapon = change(db.weapons[weapon].grade)
  const originalSet = db.sets[set]
  let nextSet = set
  if (originalSet && change(originalSet.grade)) {
    const preferred = professionArmor(professionWeapon(b.job))
    const family = armor[preferred][from] === set ? preferred : (originalSet.kind as keyof typeof armor)
    nextSet = armor[family][to]
  }
  return {
    weapon: replaceWeapon ? weapons[weaponFamily(b)][to] : weapon,
    armor: nextSet,
    enchant: !replaceWeapon ? enchant : to === 0 ? 0 : from === 0 ? initial.enchant : enchant,
    jewelry: jewelry.filter((id) => grades.indexOf(db.jewels[id].grade) <= to),
  }
}

export function sameEquipment(a: Build, b: Build) {
  return (
    a.weapon === b.weapon &&
    a.armor === b.armor &&
    hasShield(a) === hasShield(b) &&
    a.enchant === b.enchant &&
    a.jewelry.length === b.jewelry.length &&
    a.jewelry.every((id, i) => id === b.jewelry[i])
  )
}

export function equipmentText(b: Build, before?: Build) {
  const weapon = db.weapons[b.weapon]
  const set = db.sets[b.armor]
  const old = before && db.weapons[before.weapon]
  const from = old && old.grade !== weapon.grade ? gradeName(old.grade) + ' → ' : ''
  const armorGrade = set && set.grade !== weapon.grade ? gradeName(set.grade) + ' · ' : ''
  return [
    from + gradeName(weapon.grade),
    weapon.name + (b.enchant ? ' +' + b.enchant : '') + (hasShield(b) ? ' зі щитом' : ''),
    set ? armorGrade + set.name : 'Без комплекту',
  ].join(' · ')
}
