import test from 'node:test'
import assert from 'node:assert/strict'
import { actualClass, calculate, db, learned, meets, normalize, supportPool } from '../src/engine.ts'
import { partyGear, partySupport, readParty } from '../src/game-party.ts'
import { planFor } from '../src/advisor-report.ts'
import { captureParty, readSets } from '../src/sets.ts'

const item = (id, slot, enchant = 0) => ({
  id,
  name: db.weapons[id]?.name ?? 'Item #' + id,
  slot,
  enchant,
})
const skill = (id, rank, passive = false) => ({
  id,
  rank,
  passive,
  name: db.effects[id]?.name ?? 'Skill #' + id,
})
const buff = (id, rank, debuff = false) => ({ ...skill(id, rank), debuff })
function member(id, patch = {}) {
  return {
    id,
    job: 9,
    level: 78,
    name: 'Test ' + id,
    hp: 63,
    night: true,
    tattoos: { STR: 2, DEX: 1, INT: 0, WIT: 0 },
    equipment: [item(7577, 'rhand', 7), item(6657, 'neck'), item(6658, 'lfinger'), item(90001, 'feet')],
    shield: false,
    armor: 57,
    armorType: 'LIGHT',
    weaponType: 'BOW',
    shots: true,
    spellshot: 0,
    skills: [skill(239, 5, true), skill(208, 4, true)],
    effects: [buff(11004, 3), buff(11235, 2, true), buff(90000, 1)],
    ...patch,
  }
}
const rows = [
  member(42),
  member(43, { job: 92, level: 77, equipment: [item(286, 'rhand', 2)], effects: [] }),
  member(44, { job: 98, level: 80, skills: [skill(239, 5), skill(11004, 2)], effects: [] }),
  member(45, { job: 17, level: 71, skills: [skill(239, 4), skill(11004, 4)], effects: [] }),
]
const sample = { self: 42, members: rows }

test('game readback uses actual profession, equipment, learned ranks and running effects', () => {
  const party = readParty(sample, 42)
  const { build: b, skipped } = party.seats[0]
  assert.equal(actualClass(b), 9)
  assert.equal(b.job, 92)
  assert.equal(actualClass({ ...b, level: 79 }), 92)
  assert.equal(b.hp, 63)
  assert.equal(b.armor, 57)
  assert.equal(b.enchant, 7)
  assert.equal(b.tattoos.DEX, 1)
  assert.deepEqual(b.jewelry, [6657, 6658])
  assert.equal(learned(b)[208], 4)
  assert.equal(learned(b)[312], undefined)
  assert.ok(learned({ ...b, level: 79 })[208] > 4)
  assert.deepEqual(b.buffs, { 11004: 3 })
  assert.deepEqual(b.debuffs, [{ id: 11235, rank: 2, side: 'player' }])
  assert.deepEqual(skipped, ['Skill #90000'])
  assert.ok(Number.isFinite(calculate(b).dps))
  assert.deepEqual(normalize(b), b)
  assert.throws(() => readParty(sample, 43))
  assert.throws(() => readParty({ ...sample, members: [rows[0], rows[0]] }))
  assert.throws(() => readParty({ self: 0, members: [] }))
})
test('party optimizer keeps both archers and combines the real ranks of duplicate providers', () => {
  const party = readParty(sample, 42)
  const roster = partySupport(party, 42)
  assert.equal(roster.length, 1)
  assert.equal(supportPool(roster)[11004].max, 4)
  assert.equal(supportPool(roster)[11004].max, 4)
  assert.equal(supportPool(roster)[1085], undefined)
  const gear = partyGear(party, 42, party.seats[0].build).map((x) => x.build)
  const members = gear.map(({ job, level }) => ({ job, level }))
  const plan = planFor(gear[0], [], { members, mode: 'fixed', keep: false, require: [11004] }, gear)
    .variants[0]
  const builds = plan.characters.map((c) => c.result.build)
  assert.deepEqual(
    builds.map((b) => b.weapon),
    [7577, 286, 7577, 7577],
  )
  assert.equal(builds[0].buffs[11004], 4)
  assert.equal(builds[1].enchant, 2)
  const saved = readSets(JSON.stringify(captureParty(plan, [])))
  assert.equal(supportPool(saved[0].roster)[11004].max, 4)
  assert.deepEqual(
    saved.map((x) => x.build.weapon),
    [7577, 286, 7577, 7577],
  )
})
test('an incomplete set does not grant set bonuses, unknown weapons are reported and unarmed builds work', () => {
  for (const id of [0, 99999]) {
    const p = member(1, {
      job: 0,
      level: 10,
      equipment: id ? [item(id, 'rhand')] : [],
      effects: [],
      skills: [],
      armor: 0,
      armorType: 'LIGHT',
      shots: false,
    })
    const { build: b, skipped } = readParty({ self: 1, members: [p] }).seats[0]
    assert.equal(b.weapon, 0)
    assert.equal(b.armor, 0)
    assert.equal(meets(b, { kind: 'LIGHT' }), true)
    assert.equal(skipped.length, id ? 1 : 0)
    assert.equal(actualClass(b), 0)
    assert.ok(Number.isFinite(calculate(b).dps))
  }
})
