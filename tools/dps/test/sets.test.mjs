import test from 'node:test'
import assert from 'node:assert/strict'
import {
  initial,
  calculate,
  orderedBuffs,
  preset,
  withBuff,
  withDebuff,
  db,
  slots,
} from '../src/engine.ts'
import { captureSet, forAI, moveItem, readSets } from '../src/sets.ts'

const team = [
  { job: 116, level: 78 },
  { job: 97, level: 80 },
]

test('sets are independent snapshots including the roster, personal choices and separate debuff sides', () => {
  const b = withDebuff(
    withDebuff(preset(initial, [1253, 1363, 99, 312]), 122, 15, 'target'),
    115,
    1,
    'player',
  )
  const first = captureSet(b, team, [])
  const second = captureSet(b, team, [first])
  assert.notEqual(first.id, second.id)
  assert.notEqual(first.name, second.name)
  first.build.buffs[1253] = 2
  first.roster[0].level = 52
  assert.equal(second.roster[0].level, 78)
  assert.equal(second.build.buffs[1253], 3)
  assert.equal(b.buffs[1253], 3)
  assert.deepEqual(readSets(JSON.stringify([first, second])), [first, second])
  assert.deepEqual(readSets(null), [])
  assert.throws(() => readSets('broken'))
  assert.throws(() => readSets(JSON.stringify([{ ...first, id: 0 }])))
  assert.throws(() => readSets(JSON.stringify([first, first])))
})

test('the AI sees a lower rank from a Bishop and can recognize legacy songs and dances', () => {
  const b = preset(initial, [11004, 269, 274])
  const text = forAI([captureSet(b, team, [])])
  assert.match(text, /Improved Critical Attack .*рів\. 11.*Група дає лише рів\. 4 \(Cardinal\)/)
  assert.match(text, /Song of Hunter .*Пісня/)
  assert.match(text, /Dance of Fire .*Танець/)
  assert.doesNotMatch(text, /\[Обов’язково\]/)
})

test('effect priority is stable, independent of DPS and explicit in the AI text', () => {
  const b = withDebuff(
    withDebuff(preset(initial, [11014, 1363, 11017, 312, 11033]), 122, 15, 'target'),
    115,
    1,
    'player',
  )
  const saved = captureSet(b, team, [])
  saved.name = 'Лучник для фарму'
  saved.note = 'Швидкість пересування важливіша за шкоду.'
  saved.required = 2
  saved.build.buffOrder = moveItem(orderedBuffs(b), 2, 0)
  const [loaded] = readSets(JSON.stringify([saved]))
  const text = forAI([loaded])
  assert.equal(calculate(b).dps, calculate(loaded.build).dps)
  assert.deepEqual(orderedBuffs(loaded.build), [11017, 11014, 1363, 312, 11033])
  assert.match(text, /№1 — найважливіше/)
  assert.match(text, /Лучник для фарму/)
  assert.ok(text.includes(saved.note))
  assert.match(text, /Doom Cryer 78, Cardinal 80/)
  assert.match(
    text,
    /1\. \[Обов’язково\] Chant of Movement \(ID 11017, рів\. 5\).*Комбінований баф · Doom Cryer/,
  )
  assert.match(text, /2\. \[Обов’язково\] Chant of Critical Attack .*Doom Cryer.*Сила кріта \+35%/)
  assert.match(text, /3\. Chant of Victory /)
  assert.match(text, /4\. Vicious Stance .*без слота/)
  assert.match(text, /5\. Rhythm of Critical .*Ритм · Група не має/)
  assert.match(text, /бафи 3\/24, ритми, пісні й танці 1\/12, дебафи 2\/4/)
  assert.match(text, /На цілі · Hex .*рів\. 15/)
  assert.match(text, /На персонажі · Power Break .*рів\. 1/)
  assert.equal(text.match(/\[Обов’язково\]/g).length, 2)
  assert.doesNotMatch(text, /undefined|NaN|Infinity|data:image/)
})

test('one file can rank distinct examples and describe a manual target, magic, gear and empty sets', () => {
  const fire = {
    ...initial,
    job: 94,
    weapon: 6608,
    armor: 58,
    spell: 1230,
    target: 0,
    jewelry: [6658],
    tattoos: { ...initial.tattoos, INT: 4 },
    spellshot: 2,
  }
  const a = captureSet(initial, [], [])
  const b = captureSet(
    withBuff(fire, 1085, 3),
    [
      { job: 97, level: 80 },
      { job: 98, level: 78 },
    ],
    [a],
  )
  const all = moveItem([a, b], 1, 0)
  const text = forAI(all)
  assert.match(text, /Набір 1 · Archmage 78/)
  assert.match(text, /Набір 2 · Sagittarius 78/)
  assert.ok(text.includes(db.magic[1230].name))
  assert.match(text, /BSpS/)
  assert.match(text, /власна рів\. 78 · до дебафів P.Def 500/)
  assert.match(text, /INT \+4/)
  assert.ok(text.includes(db.jewels[6658].name))
  assert.ok(text.includes(db.sets[58].name))
  assert.match(text, /Acumen .*Баф · Cardinal або Hierophant ·/)
  assert.match(text, /Бафи не вибрані/)
  assert.equal(moveItem(all, 0, -1), all)
  assert.equal(moveItem(all, 1, 2), all)
})

test('a full build round-trips without losing ranks or slot assignments', () => {
  let b = preset(initial, db.support)
  for (const [id, side] of [
    [122, 'target'],
    [115, 'player'],
    [1206, 'player'],
    [1263, 'target'],
  ])
    b = withDebuff(b, id, 1, side)
  const item = captureSet(b, [], [])
  const [restored] = readSets(JSON.stringify([item]))
  const counts = slots(restored.build)
  assert.deepEqual([counts.used, counts.music, counts.debuffs], [24, 12, 4])
  assert.deepEqual(restored.build, b)
  assert.equal(
    forAI([restored])
      .split('\n')
      .filter((line) => /^\d+\. /.test(line)).length,
    36 + orderedBuffs(b).filter((id) => db.effects[id].separate).length,
  )
})
