import test from 'node:test'
import assert from 'node:assert/strict'
import {
  calculate,
  db,
  initial,
  learned,
  withBuff,
  withDebuff,
  normalize,
  slots,
  supportPool,
  orderedBuffs,
  effectTypes,
  tankCycle,
} from '../src/engine.ts'
import { planFor, fighterDps } from '../src/advisor-report.ts'
import { parseRequest, readCode, toCode } from '../src/advisor-request.ts'
import { levelSource, rosterSource, previewLevels, levelChanges } from '../src/level-preview.ts'
import { captureParty, readSets } from '../src/sets.ts'

const sourceFor = (text, choice = 0) => {
  const r = parseRequest(text, initial, [])
  return levelSource(r, planFor(initial, [], r).variants[choice])
}
const first = (preview) => preview.report.variants[0].characters[0].result
function verify(preview) {
  const { report, request } = preview
  assert.equal(report.compared, 1)
  assert.equal(report.variants.length, 1)
  const plan = report.variants[0]
  const decoded = readCode(toCode(request))
  assert.equal(decoded.mode, 'fixed')
  for (const { member, result } of plan.characters) {
    const b = result.build
    assert.equal(b.job, member.job)
    assert.equal(b.level, member.level)
    assert.deepEqual(normalize(b), b)
    const pool = supportPool(result.roster, b) ?? {}
    const ranks = learned(b)
    assert.deepEqual(
      result.priorities.map((p) => p.id),
      orderedBuffs(b),
    )
    const types = orderedBuffs(b).flatMap(effectTypes)
    assert.equal(new Set(types).size, types.length)
    for (const { id, rank } of result.priorities) {
      const max = db.effects[id].category === 'self' ? ranks[id] : pool[id]?.max
      assert.ok(rank <= max && rank > 0, id + ' at ' + member.level + ' exceeds ' + max)
      assert.equal(rank, b.buffs[id])
    }
    for (const shared of plan.common) assert.equal(b.buffs[shared.id], shared.rank)
    const actual = calculate(b).dps
    assert.ok(Number.isFinite(actual))
    assert.equal(result.dps, actual)
    assert.ok(Math.abs(result.average - (tankCycle(b, actual)?.average ?? actual)) < 1e-6)
    const space = slots(b)
    assert.ok(space.used <= 24 && space.music <= 12 && space.debuffs <= 4)
  }
  if (request.goal === 'dps') assert.ok(Math.abs(fighterDps(plan).after - plan.fighterDamage) < 1e-6)
}

test('a fixed duo can step the hero, the buffer, or both across the level 78 threshold', () => {
  const base = sourceFor('Лучник 78, варк 78')
  const before = structuredClone(base)
  const support = previewLevels(base, [78, 77])
  const hero = previewLevels(base, [77, 78])
  const both = previewLevels(base, [77, 77])
  const restored = previewLevels(base, [78, 78])
  for (const step of [support, hero, both, restored]) verify(step)
  assert.equal(first(support).build.buffs[1363], undefined)
  assert.deepEqual(first(support).roster, [{ job: 116, level: 77 }])
  assert.equal(first(hero).build.buffs[1363], 1)
  assert.equal(first(both).build.buffs[1363], undefined)
  assert.equal(first(hero).build.level, 77)
  assert.equal(first(support).build.level, 78)
  assert.deepEqual(levelChanges(base.builds[0], first(support).build).changes, ['− Chant of Victory'])
  assert.ok(levelChanges(base.builds[0], first(support).build).delta < 0)
  assert.deepEqual(first(restored).build, base.builds[0])
  assert.deepEqual(before, base)
  for (const invalid of [[81, 55], [58, 0], [1.2, 4], [78], [77, 77, 77]])
    assert.throws(() => previewLevels(base, invalid), /рівні/)
})

test('all 80 levels use the server tree, including no skills, split skills, ranks and upgrades', () => {
  for (const [hero, support] of [
    [92, 116],
    [102, 98],
    [109, 107],
  ]) {
    const base = sourceFor(
      'ADEN1 ' + JSON.stringify({ job: hero, level: 78, team: [support], self: true }),
    )
    for (let level = 1; level <= 80; level++) {
      const p = previewLevels(base, [level, level])
      verify(p)
      const { build } = first(p)
      assert.equal(build.weapon, base.builds[0].weapon)
      assert.equal(build.armor, base.builds[0].armor)
      assert.equal(build.target, base.builds[0].target)
      if (level === 1) assert.deepEqual(build.buffOrder, [])
      if (support === 107 && level === 40) {
        assert.equal(build.buffs[274], 1)
        assert.ok(!build.buffs[11033])
      }
      if (support === 107 && level === 60) {
        assert.equal(build.buffs[11033], 5)
        assert.ok(!build.buffs[274])
      }
      if (support === 116 && level === 60) assert.equal(build.buffs[11014], 9)
      if (support === 98) assert.equal(!!build.buffs[1356], level >= 78)
    }
  }
})

test('stepping a runner-up preserves only its chosen supports, slot caps and restrictions', () => {
  const b = sourceFor('Лучник 78, БД, СвС, один хіл і один бафер', 1)
  assert.equal(b.request.mode, 'search')
  const choice = previewLevels(
    b,
    b.players.map(() => 75),
  )
  verify(choice)
  assert.deepEqual(
    first(choice).roster.map((m) => m.job),
    b.players.slice(1).map((m) => m.job),
  )
  const limited = sourceFor(
    'ADEN1 {"job":92,"level":78,"team":[[116,78]],"require":[1363],"exclude":[1390],"free":2,"music":0}',
  )
  const down = previewLevels(limited, [78, 77])
  const up = previewLevels(down.source, [78, 78])
  verify(down)
  verify(up)
  assert.deepEqual(down.skipped, [1363])
  assert.match(down.report.conditions.join(' '), /Поки недоступно · Chant of Victory/)
  assert.deepEqual(up.skipped, [])
  assert.equal(first(up).priorities[0].id, 1363)
  assert.equal(first(up).priorities[0].locked, true)
  assert.ok([down, up].every((v) => slots(first(v).build).used === 2 && !first(v).build.buffs[1390]))
})

test('manual gear, debuffs, self skills and spells survive an excursion to low levels', () => {
  const manual = withDebuff(
    withBuff({ ...initial, enchant: 8, shots: false, night: true }, 313, 8),
    122,
    1,
    'target',
  )
  const source = rosterSource(manual, [{ job: 116, level: 78 }])
  const early = previewLevels(source, [15, 15])
  verify(early)
  const late = previewLevels(early.source, [78, 78])
  verify(late)
  assert.equal(first(early).build.buffs[313], undefined)
  assert.equal(first(late).build.buffs[313], 8)
  for (const v of [early, late]) {
    const b = first(v).build
    assert.equal(b.enchant, 8)
    assert.equal(b.shots, false)
    assert.equal(b.night, true)
    assert.deepEqual(b.debuffs, manual.debuffs)
    assert.equal(b.debuffs.length, 1)
  }
  const mage = sourceFor('Маг вогню 78, ПП 78')
  const young = previewLevels(mage, [1, 1])
  verify(young)
  assert.equal(first(young).build.spell, 0)
  assert.equal(first(previewLevels(young.source, [78, 78])).build.spell, 1230)
  const levelUp = (rank) =>
    first(
      previewLevels(
        rosterSource(withBuff({ ...initial, level: 65 }, 313, rank), [{ job: 116, level: 65 }]),
        [78, 78],
      ),
    ).build.buffs[313]
  assert.equal(levelUp(3), 8)
  assert.equal(levelUp(2), 2)
})

test('party step preserves identical archers, recruited supports, role weights and shared effects', () => {
  const source = sourceFor(
    'ADEN1 {"members":[[92,78,"damage",2],[92,78],[102,78],[109,78],[90,76],[107,77]],"team":[[97,80],[116,80]],"goal":"dps"}',
  )
  const p = previewLevels(source, [76, 77, 77, 77, 76, 77, 80, 80])
  verify(p)
  assert.equal(p.request.members[0].weight, 2)
  const plan = p.report.variants[0]
  assert.equal(plan.characters.length, 8)
  assert.equal(fighterDps(plan).count, 4)
  assert.deepEqual(plan.extra, [
    { job: 97, level: 80 },
    { job: 116, level: 80 },
  ])
  assert.equal(plan.characters[1].result.build.level, 77)
  assert.equal(plan.characters[0].result.build.level, 76)
  assert.ok(plan.common.some((p) => p.id === 1363))
  const next = previewLevels(source, [76, 77, 77, 77, 76, 77, 80, 77])
  verify(next)
  const items = readSets(JSON.stringify(captureParty(next.report.variants[0], [])))
  assert.equal(items.length, 8)
  for (const item of items) {
    assert.equal(item.party.goal, 'dps')
    assert.ok(!item.build.buffs[1363])
    assert.equal(item.roster.find((m) => m.job === 116).level, 77)
  }
})
