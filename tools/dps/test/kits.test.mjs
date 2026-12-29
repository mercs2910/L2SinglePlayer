import assert from 'node:assert/strict'
import test from 'node:test'
import { db, grades, initial } from '../src/engine.ts'
import { equipmentAtLevel, equipmentText, exampleEquipment } from '../src/equipment.ts'

test('example gear and tattoos follow the class table by level, own tattoos stay', () => {
  for (const [job, kit] of Object.entries(db.kits)) {
    for (const [from, weapon, set] of kit.tiers) {
      assert.ok(!weapon || db.weapons[weapon], job + ' weapon ' + weapon)
      assert.ok(db.sets[set] && grades.indexOf(db.sets[set].grade) <= 3, job + ' set ' + set)
      assert.ok(db.weapons[exampleEquipment({ job: +job, level: from }).weapon])
    }
  }
  assert.deepEqual(exampleEquipment(initial).tattoos, initial.tattoos)
  assert.deepEqual(exampleEquipment({ job: 92, level: 39 }).tattoos, { STR: 0, DEX: 0, INT: 0, WIT: 0 })
  const low = { ...initial, level: 46, ...equipmentAtLevel(initial, 46) }
  assert.deepEqual(low.tattoos, { STR: 2, DEX: 1, INT: 0, WIT: 0 })
  assert.match(equipmentText(low), /Akat Long Bow.*Plated Leather.*Тату STR\+2 DEX\+1/)
  const own = { ...initial, tattoos: { STR: 1, DEX: 0, INT: 0, WIT: 0 } }
  assert.deepEqual(equipmentAtLevel(own, 46).tattoos, own.tattoos)
})
