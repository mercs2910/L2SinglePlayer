import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { averageDps, db, initial } from '../src/engine.ts'
import { parseRequest } from '../src/advisor-request.ts'
import { planFor } from '../src/advisor-report.ts'

const java = (name) => readFileSync(new URL('../../../src/aibots/' + name, import.meta.url), 'utf8')
const numbers = (text) => text.split(',').map(Number)
// One mass or combined buff stands for every old buff it replaces.
const slots = new Map(
  [
    ...java('AiBuffs.java')
      .split('enum Slot')[1]
      .split('final int[] ids')[0]
      .matchAll(/^\s+([A-Z_]+)\(([\d, ]+)\)/gm),
  ].map((m) => [m[1], numbers(m[2])]),
)
const replaces = new Map(
  [
    ...java('AiCombinedData.java').matchAll(
      /AiCombinedData\((\d+), "[^"]+", new AbnormalType\[\] \{[^}]*\}, ([\d, ]+)\)/g,
    ),
  ].map((m) => [+m[1], numbers(m[2])]),
)
const slotsOf = (id) => {
  const single = id > 20000 ? id - 20000 : id
  const ids = [single, ...(replaces.get(single) ?? [])]
  return [...slots].filter(([, own]) => own.some((i) => ids.includes(i))).map(([name]) => name)
}
const must = (role) => {
  const table = java('AiBattleSet.java').split('enum Role')[1]
  const list =
    role === 'PET'
      ? / PET = List\.of\(([^)]*)\)/
      : new RegExp('\\b' + role + '\\([^]*?List\\.of\\(([^)]*)\\)')
  return [...table.match(list)[1].matchAll(/Slot\.(\w+)/g)].map((m) => m[1])
}
const target = (level) =>
  Object.entries(db.monsters)
    .filter(([, m]) => Math.abs(m.level - level) <= 1 && !m.undead && m.pDef > 30)
    .sort((a, b) => a[1].pDef - b[1].pDef)
    .map(([id]) => +id)
    .filter((_, i, all) => i === all.length >> 1)[0]

/** Slot -> share of the damage lost without it, in percent, the mean of these professions and levels. */
function losses(jobs) {
  const sum = new Map()
  for (const job of jobs)
    for (const level of [45, 60, 78]) {
      const members = [
        [job, level],
        [106, level],
        [107, level],
        [98, level],
        [97, level],
      ]
      const request = parseRequest(
        'ADEN1 ' + JSON.stringify({ members, mode: 'fixed', goal: 'dps' }),
        initial,
        [],
      )
      const build = {
        ...planFor(initial, [], request).variants[0].characters[0].result.build,
        target: target(level),
      }
      const full = averageDps(build)
      for (const id of Object.keys(build.buffs)) {
        const buffs = { ...build.buffs }
        delete buffs[id]
        const lost = (1 - averageDps({ ...build, buffs }) / full) * 100
        for (const slot of slotsOf(+id)) sum.set(slot, (sum.get(slot) ?? 0) + lost / jobs.length / 3)
      }
    }
  return sum
}

for (const [role, jobs] of Object.entries({
  ARCHER: [92, 102, 109],
  DAGGER: [93, 101, 108],
  MELEE: [88, 89, 113, 114],
  NUKER: [94, 103, 110],
  PET: [96, 104, 111],
}))
  test('the bots buff a ' + role + ' in the order of the damage', () => {
    const lost = losses(jobs)
    // The second old name of a combined buff casts nothing new. A prophecy exists only from 70, its mean says little.
    const seen = new Set()
    const order = must(role).filter((slot) => {
      const twin =
        [...replaces].find(
          ([id, old]) => id < 20000 && old.some((i) => slots.get(slot).includes(i)),
        )?.[0] ?? slot
      return (
        !seen.has(twin) &&
        seen.add(twin) &&
        (lost.get(slot) ?? 0) > 2 &&
        slot !== 'VICTORY' &&
        slot !== 'GUIDANCE'
      )
    })
    assert.ok(order.length >= 3, order.join())
    for (let i = 1; i < order.length; i++)
      assert.ok(
        lost.get(order[i]) - lost.get(order[i - 1]) < 2,
        order.map((slot) => slot + ' ' + lost.get(slot).toFixed(1)).join(', '),
      )
  })

test('the mana buffs of a healer come early', () => {
  const first = must('HEALER').slice(0, 3)
  for (const job of [105, 112])
    for (const level of [60, 78]) {
      const members = [
        [job, level],
        [92, level],
        [107, level],
        [98, level],
      ]
      const request = parseRequest('ADEN1 ' + JSON.stringify({ members, mode: 'fixed' }), initial, [])
      const order = planFor(initial, [], request)
        .variants[0].characters[0].result.priorities.map((p) => p.id)
        .filter((id) => db.effects[id].category !== 'music')
      assert.ok(slotsOf(order[0]).includes(first[0]), db.effects[order[0]].name)
      // Combat, magic and movement guards share the rest of the first ten places.
      for (const slot of first)
        assert.ok(
          order.slice(0, 10).some((id) => slotsOf(id).includes(slot)),
          slot,
        )
    }
})

test('a Prophet gives the fighters the prophecy with the most damage', () => {
  const known = slots.get('VICTORY').filter((id) => id === 1356 || id === 11307)
  for (const job of [92, 101, 113]) {
    const request = parseRequest(
      'ADEN1 ' + JSON.stringify({ job, level: 78, mode: 'fixed', team: [[98, 78]] }),
      initial,
      [],
    )
    const build = planFor(initial, [], request).variants[0].characters[0].result.build
    const [first, second] = known.map((id) => {
      const buffs = { ...build.buffs, [id]: 2 }
      for (const other of [1355, 1356, 1357, 11307]) if (other !== id) delete buffs[other]
      return averageDps({ ...build, buffs })
    })
    assert.ok(first >= second, job + ': ' + first + ' vs ' + second)
  }
})
