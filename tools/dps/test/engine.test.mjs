import test from 'node:test'
import assert from 'node:assert/strict'
import {
  calculate,
  db,
  initial,
  learned,
  normalize,
  preset,
  withBuff,
  actualClass,
  suggest,
  slots,
} from '../src/engine.ts'

const close = (a, b) => assert.ok(Math.abs(a - b) < 1e-8, a + ' ≠ ' + b)
const keys = (o) => Object.keys(o).map(Number)
test('Sagittarius +3 Focus vs Ketra Orc Raider: GameServer.jar reference, 121 rolls', () => {
  const { a, hit, cycle, crit, regular } = calculate(initial)
  close(a.pAtk, 2426.31802992)
  assert.equal(a.pAtkSpd, 355)
  assert.equal(a.accCombat, 119)
  assert.equal(crit, 0.248)
  assert.equal(hit, 0.741)
  assert.equal(cycle, 2815)
  close(regular, 792.9338842975206)
  for (const [ids, critical, dps] of [
    [[], 1595.5785123966941, 261.1241230127857],
    [[1242], 2150.99173553719, 297.38244528279733],
    [[1242, 274], 2900.7355371900826, 346.32699908107395],
  ]) {
    const r = calculate(preset(initial, ids))
    close(r.critical, critical)
    close(r.dps, dps)
    assert.equal(r.crit, crit)
    assert.equal(r.regular, regular)
  }
})
test('buff ranks, stacking groups, target direction and the critical cap', () => {
  const b = preset(initial, [1242, 274, 1363, 1356, 1253])
  assert.deepEqual(b.buffs, { 1253: 3, 274: 1, 1356: 1 })
  close(calculate(b).a.critDmg, 1.35 ** 2)
  close(calculate(withBuff(b, 1242, 1)).a.critDmg, 1.3 * 1.35)
  assert.equal(calculate(preset(initial, [1077, 269, 1363])).a.critRate, 500)
  assert.equal(calculate(preset(initial, [1357])).a.critDmg, 1)
  const back = calculate(preset({ ...initial, position: 'back' }, [1357]))
  assert.equal(back.a.critDmg, 1.2)
  assert.ok(back.hit > calculate(initial).hit)
  const dagger = preset({ ...initial, job: 108, weapon: 6590 }, [355, 357])
  assert.deepEqual(dagger.buffs, { 357: 1 })
  assert.equal(calculate(dagger).a.critDmgPos, 0.7)
  assert.equal(calculate({ ...dagger, position: 'side' }).a.critDmgPos, 1.3)
  assert.equal(calculate({ ...dagger, position: 'back' }).a.critDmgPos, 1.6)
})
test('class inheritance, grade penalty, low HP and weapon checks', () => {
  const lower = normalize({ ...initial, level: 74, buffs: { 313: 8 } })
  assert.equal(actualClass(lower), 9)
  assert.equal(learned(lower)[431], undefined)
  assert.equal(learned(initial)[431], 1)
  assert.equal(learned(initial)[208], 52)
  assert.equal(calculate(lower).penalty, true)
  assert.equal(calculate({ ...lower, weapon: 289, armor: 49 }).penalty, false)
  assert.deepEqual(normalize({ ...lower, weapon: 6590 }).buffs, {})
  const titan = { ...initial, job: 113, weapon: 6607, armor: 40 }
  assert.deepEqual(preset(titan, [176, 420]).buffs, {})
  const active = preset({ ...titan, hp: 30 }, [176, 420])
  assert.ok(calculate(active).dps > calculate(titan).dps)
  assert.deepEqual(normalize({ ...active, job: 92 }).buffs, {})
})
test('physical shots, enchantment over +3, dual half-hits, manual targets', () => {
  const base = calculate(initial)
  const uncharged = calculate({ ...initial, shots: false })
  assert.ok(Math.abs(base.regular - 2 * uncharged.regular) < 1)
  const pa = (n) => calculate({ ...initial, enchant: n }).a.pAtk
  close(pa(4) - pa(3), 2 * (pa(3) - pa(2)))
  const dual = calculate({ ...initial, job: 88, weapon: 6580 })
  assert.equal(dual.dual, true)
  assert.equal(dual.reuse, 0)
  assert.ok(dual.regular > 0)
  for (const [rEvas, hit] of [
    [0, 0.981],
    [250, 0.201],
  ])
    assert.equal(calculate({ ...initial, target: 0, custom: { ...initial.custom, rEvas } }).hit, hit)
})
test('spell timing, charges, magic crit and resist', () => {
  const mage = { ...initial, job: 94, weapon: 6608, armor: 58, spell: 1230 }
  const r = calculate(mage)
  assert.equal(r.ranks[1230], 28)
  assert.equal(r.hit, 0.97)
  assert.equal(r.cycle, Math.max(r.reuse, r.cast))
  assert.ok(r.regular > calculate({ ...mage, spellshot: 0 }).regular * 1.99)
  assert.ok(calculate(preset(mage, [1303])).crit > r.crit)
  assert.ok(calculate(preset(mage, [1059, 1085, 349, 365])).dps > r.dps)
  assert.equal(calculate(preset(mage, [1242, 274])).dps, r.dps)
  assert.equal(normalize({ ...mage, level: 12 }).spell, 0)
})
test('every class, spell, personal buff, target, set, weapon and support rank produces finite results', () => {
  function check(b) {
    const r = calculate(b)
    assert.ok(
      [r.dps, r.regular, r.critical, r.cycle, r.average, ...Object.values(r.a)].every(Number.isFinite),
      JSON.stringify(b),
    )
    assert.ok(r.dps >= 0 && r.hit >= 0 && r.hit <= 1 && r.crit >= 0 && r.crit <= 1 && r.cycle > 0)
  }
  for (const job of keys(db.classes))
    for (const level of [1, 19, 20, 39, 40, 52, 61, 75, 76, 77, 78, 80]) {
      const b = { ...initial, job, level, hp: 30 }
      check(b)
      for (const i of keys(learned(b))) {
        if (db.magic[i]) check({ ...b, spell: i })
        if (db.effects[i]?.category === 'self') check(preset(b, [i]))
      }
    }
  for (const id of db.support)
    for (let r = 1; r <= db.effects[id].max; r++) check(withBuff(initial, id, r))
  for (const weapon of keys(db.weapons)) check({ ...initial, weapon, enchant: 4 })
  for (const armor of keys(db.sets)) check({ ...initial, armor })
  for (const target of keys(db.monsters)) check({ ...initial, target })
})
test('automatic selection keeps current ranks and respects limits, conditions and groups', () => {
  const b = withBuff(initial, 1253, 1)
  const a = suggest(b, 5),
    all = suggest(b, 30)
  assert.equal(keys(a.buffs).length, 6)
  assert.equal(a.buffs[1253], 1)
  assert.equal(all.buffs[1242], undefined)
  assert.ok(calculate(all).dps >= calculate(a).dps)
  for (const job of keys(db.classes)) {
    const start = { ...initial, job, passives: false }
    const end = suggest(start, 30)
    assert.ok(calculate(end).dps >= calculate(start).dps)
    assert.deepEqual(normalize(end), end)
    const groups = keys(end.buffs).map((k) => db.effects[k].group)
    assert.equal(new Set(groups).size, groups.length)
    assert.ok(slots(end).used <= db.limits.MaxBuffAmount)
    assert.ok(slots(end).music <= db.limits.MaxDanceAmount)
  }
  assert.equal(slots(initial).max, 28)
  assert.equal(slots(preset(initial, [312, 274, 1077])).used, 2)
  const full = preset({ ...initial, passives: false }, [...db.support, 99, 131, 313])
  assert.equal(slots(full).used, 24)
})

test('local data overlays supply Shining Bow Focus and the epic doubles', () => {
  const bow = calculate({ ...initial, weapon: 6594 })
  assert.equal(bow.a.critRate, calculate(initial).a.critRate)
  assert.ok(bow.reuse < calculate(initial).reuse)
  assert.match(db.monsters[50200].name, /Queen Ant/)
  assert.ok(db.monsters[50200].BOW > 1)
})
