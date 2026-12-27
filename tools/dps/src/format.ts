import {
  db,
  operations,
  lineage,
  actualClass,
  durationAt,
  reuseAt,
  takesNoSlot,
  type Supporter,
  type Build,
  type Condition,
  type Side,
} from './engine.ts'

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
        '−' + fmt(100 * (1 - value), 2) + '% ' + (stat === 'pDef' ? 'P.Def' : 'M.Def'),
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
  castTime: 'Час застосування вміння',
  holyPower: 'Святість',
  darkPower: 'Темрява',
  pAtkRange: 'Дальність атаки',
  physicalSkillPower: 'Сила фіз. умінь',
  regCp: 'Відновлення CP',
  transDamToPlayer: 'Перенесення шкоди на танка',
  defCritDamage: 'Отримана шкода від фіз. кріта',
  defCritRate: 'Шанс отримати фіз. кріт',
  reflectSkillPhysic: 'Відбиття фіз. дебафів',
  reflectSkillMagic: 'Відбиття маг. дебафів',
  vengeanceMdam: 'Відбиття атакувальної магії',
  manaCharge: 'MP від Recharge',
  manaPerSecond: 'MP щосекунди',
  instantCp: 'CP одразу',
  cpPerSecond: 'CP щосекунди',
  damageToMp: 'Шкода від одиночної магії по монстру в MP',
  barrier: 'Бар’єр',
  healPower: 'Сила лікування',
  healPowerPercent: 'Сила лікування',
  vampireAll: 'Відновлення HP від завданої шкоди',
  BOW: 'Опір лукам',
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
  shieldDefAngle: 'Кут блоку щитом',
  magicSuccRes: 'Опір успішній магії',
  PARALYZE: 'Опір паралічу',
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
  'vampireAll',
  'damageToMp',
  'healPowerPercent',
  'vengeanceMdam',
  'transDamToPlayer',
  'reflectSkillPhysic',
  'reflectSkillMagic',
  'cancelVuln',
  'debuffVuln',
  'BOW',
])

const notes: Record<number, string> = {
  438: 'Самовоскресіння після загибелі.',
  1284: 'Відбиває будь-яку шкоду лише протягом 20 с. Поза постійним набором.',
  1410: 'Воскресіння зі збереженням ефектів.',
  1411: 'Імунітет до дебафів для члена групи.',
  1418: 'Невразливість до першої дії.',
  1427: 'Невразливість. Повтор на того самого гравця через 10 хв.',
  11061: 'Один кидок на всю групу. Показано DPS орла й середнє за обома результатами.',
  11071: 'Бонус залежить від зброї. Замінює Mass Hardened Armor.',
  11072: 'Бонус залежить від броні. Замінює Mass Hardened Weapon.',
  11075: 'Може спрацювати під час Mechanist Spirit з дробильною зброєю.',
  11077: 'Від ударів дробильною зброєю. Вибери від одного до п’яти накопичень.',
  11079: 'Дебаф від пасивного вміння коваля Expose Weak Point.',
  11106: 'Очищення. Повтор на того самого гравця через 120 с.',
  11107: 'Діє разом зі звичайним берсом. Повтор на того самого гравця через 120 с.',
  11112: 'Шанс 5% від звичайного удару, 25% від бойового вміння барда.',
  11155: 'Поєднується з однією короткою аурою танка.',
  11157: 'Повтор на того самого гравця через 120 с.',
  11173: 'На всю групу після Aggression.',
  11184: 'Дебаф від кубика танка.',
  11185: 'Дебаф від пантери.',
  11232: 'Лікування одразу й шанс додаткового лікування під ударами.',
  11300: 'Захищає бафи цього Prophet від зняття.',
  11301: 'Перший нападник у ближньому бою отримує мітку і штраф до швидкості атаки.',
  11310: 'Наслідок Sanctuary Pulse.',
  11311: 'Наслідок Sacred Sweep.',
  11312: 'Зниження швидкості атаки від Guardian’s Rebuke.',
  11313: 'Ослаблення захисту від Guardian’s Rebuke.',
  11315: 'Після удару по персонажу з Counter Critical. Діє тільки у ближньому бою.',
  11352: 'Взаємовиключний з Counter Critical і Protection Shield of Pa’agrio.',
  11359: 'Варк може активувати ударом або магією з шансом 15%.',
  11363:
    'Замінює Counter Critical, Chant of Protection Spirit, Earth Chant, Earth Motive та Greater Shield.',
  11365: 'Овер може активувати лікуванням, печатками або атакувальною магією з шансом 15%.',
}

const variants: Record<number, string> = {
  11080: 'коваль',
  11312: 'швидкість',
  11313: 'захист',
  11315: 'спрацювання',
}
export const skillLabel = (id: number) =>
  db.effects[id].name + (variants[id] ? ' (' + variants[id] + ')' : '')

export function effectNote(id: number, rank: number) {
  const e = db.effects[id]
  const duration = durationAt(e, rank),
    reuse = reuseAt(e, rank)
  const time = duration
    ? duration >= 120 && duration % 60 === 0
      ? duration / 60 + ' хв'
      : duration + ' с'
    : ''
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
  const music = e.category === 'music'
  const target =
    music || e.category === 'debuff' || e.category === 'self'
      ? ''
      : e.clan
        ? 'На групу й клан'
        : e.party
          ? 'На групу'
          : e.other
            ? 'На іншого учасника'
            : 'На одного'
  const price = e.mp?.[rank - 1] ? (music ? 'Базово ' : '') + e.mp[rank - 1] + ' MP' : ''
  const note =
    e.group === 'SONG_OF_ELEMENTAL'
      ? 'Відкат 180 с. Один стихійний ритм на групу. Зникає при виході. Після вступу зачекай 30 с.'
      : e.pair?.note || (music && e.pair?.replaces.map((i) => db.effects[i].name).join(' + '))
  const counter = e.counter?.[0]?.[2][rank - 1]
  return [
    target,
    time,
    price,
    e.hp?.[rank - 1] && e.hp[rank - 1] + ' HP',
    e.ore?.[rank - 1] && e.ore[rank - 1] + ' Spirit Ore',
    takesNoSlot(e) && 'Без слота',
    reuse >= 30 && e.group !== 'SONG_OF_ELEMENTAL' && 'Базовий відкат ' + fmt(reuse, 1) + ' с',
    note,
    (e.mods.length || e.details?.length || e.defence?.length) && notes[id],
    counter &&
      'Після отриманого удару з шансом 50% сила кріта зблизька ' +
        signed((counter - 1) * 100) +
        '% на 15 с. Випадковий бонус не додано до постійного DPS.',
    e.trigger
      ? 'Ефект від іншого вміння. Увімкни вручну для оцінки під час дії.'
      : e.situational && 'Ситуативне вміння.',
  ]
    .filter(Boolean)
    .join(' · ')
}

const kinds: Record<string, string> = {
  SWORD: 'меч',
  BLUNT: 'дробильна зброя',
  DAGGER: 'кинджал',
  DUALDAGGER: 'парні кинджали',
  DUAL: 'парні мечі',
  FIST: 'кулаки',
  DUALFIST: 'кастети',
  POLE: 'спис',
  BOW: 'лук',
  MAGIC: 'магічна зброя',
  SHIELD: 'щит',
  LIGHT: 'легка броня',
  HEAVY: 'важка броня',
}
function conditionLabel(c: Condition) {
  const kind = (s: string) =>
    s
      .split(',')
      .map((k) => kinds[k] ?? k)
      .join(' або ')
  const terms = [
    c.kind && kind(c.kind),
    ...(c.also ?? []).map(kind),
    c.slot === 'lrhand' && 'дворучна зброя',
    c.hp && 'HP ≤ ' + c.hp + '%',
    c.active_effect_id && 'під ' + db.effects[+c.active_effect_id].name,
    c.night && (c.night === 'true' ? 'вночі' : 'вдень'),
    c.front && (c.front === 'true' ? 'спереду' : 'не спереду'),
    c.behind && (c.behind === 'true' ? 'зі спини' : 'не зі спини'),
  ].filter(Boolean)
  return (c.invert ? 'крім ' : '') + terms.join(' + ')
}

// The standalone skill reference has no character or target. Include each
// condition there instead of silently applying the example archer's gear.
export function description(b: Build | null, id: number, rank: number, side: Side = 'player') {
  const fields = ['mods', 'defence', 'details'] as const
  const e = db.effects[id]
  const ops = fields.flatMap((field) =>
    b
      ? operations(b, id, rank, field, side).map((m) => ({ ...m, condition: '' }))
      : (e[field] ?? []).map(([stat, op, values, c]) => ({
          stat,
          op,
          value: values.length === 1 ? values[0] : values[rank - 1],
          condition: conditionLabel(c),
        })),
  )
  if (id === 11235)
    return 'Опір зброї ближнього бою ' + signed((ops[0].value - 1) * 100) + '%. Не діє на луки й магію.'
  const text = ops
    .map(({ stat, op, value }, i) => {
      const condition = ops[i].condition
      const prefix = condition && condition !== ops[i - 1]?.condition ? '[' + condition + '] ' : ''
      const v =
        op === 'mul'
          ? signed((value - 1) * 100, 2) + '%'
          : signed(op === 'sub' ? -value : value, 2) + (percentStats.has(stat) ? '%' : '')
      if (stat === 'critRate' && op === 'add') return prefix + 'Рейтинг кріта ' + v
      if (stat === 'mCritRate' && op === 'add')
        return prefix + 'Шанс маг. кріта ' + signed(value, 1) + ' в. п.'
      if (db.effects[id].pair && (stat === 'cancel' || stat.endsWith('Res')))
        return prefix + names[stat] + ' ' + v + '%'
      if (stat === 'debuffVuln' && db.effects[id].tank)
        return prefix + 'Опір дебафам ' + signed(op === 'sub' ? value : -value) + '%'
      return (
        prefix +
        (id === 11061 && stat === 'pAtk'
          ? 'Орел · '
          : id === 11061 && stat === 'pDef'
            ? 'Решка · '
            : '') +
        (names[stat] ?? stat) +
        ' ' +
        v
      )
    })
    .join(' · ')
  return text || (fields.some((f) => e[f]?.length) ? '' : (notes[id] ?? ''))
}
