import test from 'node:test'
import assert from 'node:assert/strict'
import {
  averageDps,
  buffCycle,
  calculate,
  db,
  fitSupport,
  hasShield,
  initial,
  learned,
  meets,
  normalize,
  operations,
  overlaps,
  ownPartySkills,
  preset,
  slots,
  suggest,
  supportPool,
  takesNoSlot,
  targetDebuffs,
  uptimeFor,
  withBuff,
  withDebuff,
  spellPower,
  validSpellTarget,
} from '../src/engine.ts'
import { advise, prepareHero } from '../src/advisor.ts'
import { parseRequest } from '../src/advisor-request.ts'
import { adviseParty } from '../src/party-advisor.ts'
import { description, effectNote } from '../src/format.ts'
import { captureSet, readSets, forAI } from '../src/sets.ts'

const actor = (job, level = 78) => ({ job, level })
const from = (job, level) => supportPool([actor(job, level)])
const hero = (job, level) => prepareHero(initial, actor(job, level), true)
const close = (a, b) => assert.ok(Math.abs(a - b) < 1e-7, a + ' vs ' + b)
const parse = (text) => parseRequest(text, initial, [])

test('every learned rank has usable reference text, including conditional modifiers', () => {
  for (const e of Object.values(db.effects)) {
    for (let rank = 1; rank <= e.max; rank++) {
      const reference = [description(null, e.id, rank), effectNote(e.id, rank)].join(' ').trim()
      assert.ok(reference, e.name + ' ' + rank)
      assert.doesNotMatch(reference, /undefined|NaN|Infinity/, e.name + ' ' + rank)
    }
  }
})

test('Seal of Judgment only powers up debuffs on the same actor', () => {
  const burden = withDebuff(initial, 11297, 7, 'player')
  const other = withDebuff(burden, 11291, 1, 'target')
  const same = withDebuff(burden, 11291, 1, 'player')
  close(calculate(other).a.mAtk, calculate(initial).a.mAtk)
  close(calculate(same).a.mAtk, calculate(initial).a.mAtk * 0.81)
  assert.match(description(other, 11297, 7, 'target'), /Маг. атака -19%/)
  assert.doesNotMatch(description(other, 11297, 7, 'player'), /Маг. атака/)
  assert.match(description(null, 11297, 7), /під Seal of Judgment/)
})

test('PARTY_OTHER effects require a different caster even with two of the same profession', () => {
  for (const [job, id] of [
    [98, 11300],
    [98, 11301],
    [90, 11156],
  ]) {
    for (const copies of [1, 2]) {
      const members = [actor(92), ...Array.from({ length: copies }, () => actor(job))]
      const v = adviseParty(initial, { members, require: [id] }).variants[0]
      assert.equal(v.characters[0].result.build.buffs[id], 1)
      for (const c of v.characters.slice(1)) {
        assert.equal(c.result.build.buffs[id], copies === 1 ? undefined : 1)
        assert.notEqual(c.result.priorities.find((p) => p.id === id)?.source, 'Своє')
      }
    }
  }
})

test('Warcryer, Overlord, Prophet and Bishop learn different Berserker ranks after each transfer', () => {
  for (const [job, id] of [
    [116, 11350],
    [115, 1261],
  ]) {
    for (const [level, rank] of [
      [43, undefined],
      [44, 3],
      [47, 3],
      [48, 4],
      [51, 4],
      [52, 5],
      [80, 5],
    ])
      assert.equal(from(job, level)[id]?.max, rank)
    assert.equal(from(job, 80)[1062], undefined)
    assert.deepEqual(db.effects[id].mods, db.effects[11350].mods)
    assert.deepEqual(
      db.effects[id].mods.find(([key]) => key === 'pAtk')[2],
      [1.05, 1.06, 1.06, 1.07, 1.08],
    )
    assert.deepEqual(operations(initial, id, 5), operations(initial, 1062, 5))
    assert.ok(overlaps(21062, id))
    assert.ok(!overlaps(11107, id))
  }
  for (const [level, rank] of [
    [29, undefined],
    [30, 1],
    [35, 2],
    [39, 2],
    [40, 3],
    [45, 3],
    [46, 4],
    [52, 5],
  ]) {
    assert.equal(from(98, level)[1062]?.max, rank)
    assert.equal(from(97, level)[1062]?.max, rank && Math.min(2, rank))
  }
  assert.equal(fitSupport(preset(initial, [21062]), from(116, 48)).buffs[11350], 4)
  assert.equal(fitSupport(preset(initial, [11350]), from(97, 80)).buffs[21062], 2)
  assert.equal(fitSupport(preset(initial, [1356]), from(116, 80)).buffs[1363], undefined)
  assert.match(description(initial, 1062, 4), /Фіз. атака \+7,25%/)
  assert.match(description(initial, 11350, 4), /Фіз. атака \+7%/)
  for (const level of [44, 48]) {
    const pp = actor(98, level),
      wc = actor(116, level)
    const mixed = adviseParty(initial, { members: [actor(92), pp, wc], require: [1062], goal: 'dps' })
      .variants[0]
    assert.ok(mixed.common.some((c) => c.id === 21062 && c.rank === (level === 44 ? 3 : 4)))
  }
})

test('the strongest Berserker wins a generic request and the tank drops only removable casts', () => {
  const supports = [actor(97), actor(116), actor(107)]
  const solo = advise(initial, supports, { require: [1062] }).variants[0]
  assert.equal(solo.build.buffs[11350], 5)
  assert.equal(solo.priorities[0].id, 11350)
  const members = [actor(92), actor(90), ...supports]
  const v = adviseParty(initial, { members, require: [1062], goal: 'dps' }).variants[0]
  for (const id of [11350, 11107]) {
    assert.deepEqual(v.common.find((c) => c.id === id).removeFrom, [2])
    assert.equal(v.characters[1].result.build.buffs[id], undefined)
    assert.equal(v.characters[0].result.build.buffs[id], db.effects[id].max)
  }
  const ban = adviseParty(initial, { members, exclude: [1062, 11107] }).variants[0]
  assert.equal(ban.actions.removals, 0)
  assert.ok(
    ban.characters.every((c) =>
      c.result.priorities.every((p) => !overlaps(p.id, 1062) && p.id !== 11107),
    ),
  )
})

test('prophecies and chants have two Lu4 ranks, the same physical critical bonus and distinct costs', () => {
  for (const [job, id] of [
    [116, 1363],
    [116, 11355],
    [98, 1356],
    [98, 11307],
    [105, 1355],
    [112, 1357],
    [115, 11362],
  ]) {
    for (const [level, rank] of [
      [69, undefined],
      [70, 1],
      [74, 1],
      [75, 2],
    ])
      assert.equal(from(job, level)[id]?.max, rank, id + ' at ' + level)
    assert.ok(overlaps(id, 1363))
  }
  for (const id of [1356, 1363, 11307, 11355]) {
    for (const rank of [1, 2]) {
      const b = { ...initial, passives: false, armor: 0 }
      const plain = calculate(b).a
      const a = calculate(withBuff(b, id, rank)).a
      close(a.critDmg, rank === 1 ? 1.06 : 1.1)
      close(a.pAtk / plain.pAtk, rank === 1 ? 1.03 : 1.05)
      assert.equal(a.critRate, plain.critRate)
      assert.equal(a.accCombat - plain.accCombat, id === 1356 ? 0 : rank + 1)
      assert.equal(a.mCritRate - plain.mCritRate, rank === 1 ? 10 : 15)
    }
  }
  assert.match(description(initial, 1356, 2), /Макс. MP \+20%/)
  assert.match(description(initial, 1363, 2), /Макс. HP \+15%/)
  assert.match(effectNote(1363, 2), /284 MP · 50 Spirit Ore/)
  assert.match(effectNote(1356, 1), /72 MP · 5 Spirit Ore/)
  assert.match(effectNote(31307, 2), /216 MP · 50 Spirit Ore/)
})

test('the two protection rules apply symmetrically and keep unrelated offensive choices', () => {
  for (const counter of [11305, 31305])
    for (const id of [11352, 11363]) {
      assert.deepEqual(preset(initial, [counter, id]).buffOrder, [id])
      assert.deepEqual(preset(initial, [id, counter]).buffOrder, [counter])
    }
  for (const id of [1391, 11354, 1389, 21389, 11352]) {
    assert.deepEqual(preset(initial, [11363, id]).buffOrder, [id])
    assert.deepEqual(preset(initial, [id, 11363]).buffOrder, [11363])
  }
  for (const id of [1390, 11353, 1388, 21388])
    assert.deepEqual(preset(initial, [11363, id]).buffOrder, [11363, id])
  assert.deepEqual(preset(initial, [11352, 1391]).buffOrder, [11352, 1391])
})

test('one shared coin roll, temporary bard and knight effects use their actual joint outcomes', () => {
  const full = preset(initial, [11061, 11107, 11051, 11155, 11071, 11106, 11033])
  assert.deepEqual([slots(full).used, slots(full).music], [2, 1])
  assert.deepEqual(
    [1, 2, 3].map((r) => uptimeFor(11107, r)),
    [30 / 240, 45 / 240, 60 / 240],
  )
  assert.deepEqual(
    [1, 2].map((r) => uptimeFor(11051, r)),
    [30 / 300, 30 / 180],
  )
  assert.equal(uptimeFor(11061, 4), 0.5)
  const cycle = buffCycle(full, calculate(full).dps)
  assert.equal(cycle.windows.length, 3)
  let expected = 0
  for (const coin of [false, true])
    for (const dance of [false, true])
      for (const knight of [false, true]) {
        let sample = preset(initial, [11155, 11071, 11106, 11033])
        if (coin) sample = withBuff(sample, 11061, 4)
        if (dance) sample = withBuff(sample, 11107, 3)
        if (knight) sample = withBuff(sample, 11051, 2)
        expected += calculate(sample).dps * 0.5 * (dance ? 0.25 : 0.75) * (knight ? 1 / 6 : 5 / 6)
        if (!coin && !dance && !knight) close(calculate(sample).dps, cycle.baseline)
      }
  close(averageDps(full), expected)
  assert.match(description(initial, 11061, 4), /Орел · Фіз. атака \+8%.*Решка · Фіз. захист \+8%/)
  const party = adviseParty(initial, {
    members: [actor(92), actor(102), actor(117, 60)],
    require: [11061],
  }).variants[0]
  assert.equal(party.common.filter((c) => c.id === 11061).length, 1)
  assert.ok(party.characters.every((c) => c.result.build.buffs[11061] === 2))
})

test('dwarf buffs use one mutually exclusive slotless choice and the matching equipment', () => {
  const dagger = hero(117)
  const hammer = hero(118)
  assert.equal(db.weapons[dagger.weapon].kind, 'DAGGER')
  assert.equal(db.sets[dagger.armor].kind, 'LIGHT')
  assert.equal(db.weapons[hammer.weapon].kind, 'BLUNT')
  assert.equal(ownPartySkills(actor(117, 39))[11061], undefined)
  assert.equal(ownPartySkills(actor(118, 62))[11071], 3)
  assert.equal(operations(dagger, 11066, 3)[0].value, 1.25)
  assert.equal(operations({ ...dagger, armor: hammer.armor }, 11066, 3).length, 0)
  assert.equal(operations({ ...dagger, weapon: hammer.weapon }, 11066, 3).length, 0)
  assert.equal(operations(hammer, 11076, 3).find((m) => m.stat === 'critRate').value, 50)
  assert.equal(operations(dagger, 11076, 3).length, 0)
  assert.match(description(initial, 11071, 4), /Дальність атаки \+100/)
  assert.match(description(dagger, 11071, 4), /Шанс кріта \+18%/)
  assert.match(description(hammer, 11072, 4), /Фіз. захист \+15%/)
  assert.deepEqual(preset(initial, [11072, 11071]).buffOrder, [11071])
  assert.equal(slots(preset(initial, [11072, 11071])).used, 0)
  assert.deepEqual(parse('Лучник 78 з ковалем 62 і спойлером 60, додай монетку').team, [
    actor(118, 62),
    actor(117, 60),
  ])
  assert.deepEqual(parse('Лучник 78, БД, варк, без танцю берса').exclude, [11107])
})

test('Stigma changes only melee traits on the target and a landed Armor Crush reduces both defences', () => {
  assert.equal(targetDebuffs([actor(112, 39)])[11235], undefined)
  assert.equal(targetDebuffs([actor(112, 40)])[11235].max, 1)
  assert.equal(targetDebuffs([actor(112, 74)])[11235].max, 8)
  for (const job of [92, 97, 98, 94, 117, 118, 90]) {
    const b = { ...hero(job), target: 0 },
      plain = calculate(b)
    const hit = calculate(withDebuff(b, 11235, 8, 'target'))
    if ([117, 118, 90].includes(job)) {
      close(hit.target[db.weapons[b.weapon].kind], 0.6)
      assert.ok(Math.abs(hit.dps / plain.dps - 1.4) < 0.003)
    } else close(hit.dps, plain.dps)
    close(calculate(withDebuff(b, 11235, 8, 'player')).dps, plain.dps)
    const t = calculate(withDebuff(b, 11080, 1, 'target')).target
    close(t.pDef, plain.target.pDef * 0.7)
    close(t.mDef, plain.target.mDef * 0.7)
  }
})

test('triggers are selectable for a snapshot and never counted as permanent buffs', () => {
  const roster = [97, 98, 105, 115, 116, 107, 90].map((j) => actor(j))
  const pool = supportPool(roster)
  for (const id of [1284, 11173, 11315, 11359, 11365, 11156, 11157, 11230, 11361]) {
    assert.ok(db.effects[id].situational, String(id))
    assert.ok(pool[id], String(id))
    assert.ok(takesNoSlot(db.effects[id]), String(id))
  }
  const solo = advise(initial, roster, { self: true }).variants[0]
  const quick = suggest(initial, 30, pool)
  for (const b of [solo.build, quick]) assert.ok(b.buffOrder.every((i) => !db.effects[i].situational))
  const hammer = hero(118)
  close(calculate(preset(hammer, [11305])).a.critDmg, calculate(hammer).a.critDmg)
  close(calculate(preset(hammer, [11305, 11315])).a.critDmg, calculate(hammer).a.critDmg * 1.35)
  close(calculate(preset(initial, [11305, 11315])).a.critDmg, calculate(initial).a.critDmg)
  assert.equal(learned(actor(118, 61))[11077], undefined)
  assert.equal(learned(actor(118, 62))[11077], 5)
  assert.equal(learned(actor(91, 69))[11169], 1)
  assert.equal(learned(actor(91, 75))[11169], 3)
  assert.equal(learned(actor(90, 75))[11169], undefined)
  assert.equal(ownPartySkills(actor(90))[11156], undefined)
  assert.equal(from(90, 49)[11156].max, 1)
  assert.equal(advise(initial, roster, { require: [11359] }).variants[0].build.buffs[11359], 4)
  assert.deepEqual(parse('Лучник, ПП, додай Counter Critical').require, [11305])
})

test('a shield is available only with one-handed gear and disabling it survives saved builds', () => {
  const tank = hero(90)
  assert.ok(hasShield(tank))
  assert.ok(!hasShield(initial))
  const ready = normalize(preset(tank, [11158]))
  assert.equal(ready.buffs[11158], 1)
  assert.ok(meets(tank, db.effects[11158].requires))
  const off = normalize({ ...ready, shield: false })
  assert.ok(!hasShield(off))
  assert.equal(off.buffs[11158], undefined)
  const saved = readSets(JSON.stringify([captureSet(off, [], [])]))
  assert.equal(saved[0].build.shield, false)
  assert.match(forAI([captureSet(ready, [], [])]), /зі щитом/)
  assert.doesNotMatch(forAI(saved), /зі щитом/)
})

test('healer and Prophet light spells unlock at 40, Ritual shortens the cast before rounding', () => {
  for (const job of [97, 98, 105, 112]) {
    const b = hero(job),
      plain = calculate(b)
    assert.equal(hero(job, 39).spell, 0)
    assert.equal(hero(job, 40).spell, job === 98 ? 11290 : 11220)
    const magic = db.magic[b.spell]
    assert.equal(magic.element, 4)
    assert.equal(magic.power[0], 39)
    assert.equal(magic.power.at(-1), 87)
    const quick = calculate(preset(b, [11361]))
    assert.equal(quick.a.mAtkSpd, plain.a.mAtkSpd)
    assert.equal(quick.reuse, plain.reuse)
    assert.equal(
      quick.cast,
      Math.max(550, Math.trunc(Math.trunc(((magic.cast * 0.85) / plain.a.mAtkSpd) * 333) * 0.7)),
    )
    assert.ok(quick.cast < plain.cast)
    assert.ok(quick.dps > plain.dps)
    assert.match(effectNote(11361, 8), /1250 HP/)
  }
  assert.equal(learned(actor(115, 71))[11367], undefined)
  assert.equal(learned(actor(115, 72))[11367], 1)
  assert.equal(db.magic[11367].reuse[0], 75000)
})

test('Final Verdict checks target health and Seal, Holy Strike requires undead, area spells count one hit', () => {
  const b = normalize({ ...hero(98), spell: 11296 })
  assert.equal(b.spell, 11296)
  const low = { ...b, targetLowHp: true }
  const sealed = withDebuff(low, 11291, 1, 'target')
  close(spellPower(b, 13), 110 * 0.7)
  close(spellPower(withDebuff(b, 11291, 1, 'target'), 13), 110 * 0.7)
  close(spellPower(low, 13), 110)
  close(spellPower(withDebuff(low, 11291, 1, 'player'), 13), 110)
  close(spellPower(sealed, 13), 110 * 1.15)
  assert.ok(calculate(sealed).dps > calculate(low).dps && calculate(low).dps > calculate(b).dps)
  assert.match(forAI([captureSet(sealed, [], [])]), /HP цілі ≤30%/)
  const paladin = { ...hero(90), spell: 49 }
  assert.equal(normalize(paladin).spell, 0)
  const target = +Object.keys(db.monsters).find((i) => db.monsters[i].undead)
  assert.ok(validSpellTarget({ ...paladin, target }, 49))
  assert.equal(normalize({ ...paladin, target }).spell, 49)
  assert.equal(normalize({ ...paladin, target: 0, custom: { ...paladin.custom, undead: 1 } }).spell, 49)
  for (const job of [97, 105, 112]) {
    assert.equal(learned(actor(job, 51))[11221], undefined)
    assert.equal(learned(actor(job, 52))[11221], 1)
    assert.equal(learned(actor(job, 65))[11222], job === 112 ? undefined : 1)
    for (const spell of job === 112 ? [11221] : [11221, 11222])
      assert.ok(calculate({ ...hero(job), spell }).dps > 0)
  }
})
