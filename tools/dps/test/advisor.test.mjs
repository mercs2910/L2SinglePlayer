import test from 'node:test'
import assert from 'node:assert/strict'
import {
  db,
  initial,
  calculate,
  averageDps,
  takesNoSlot,
  normalize,
  supportPool,
  orderedBuffs,
  slots,
  effectTypes,
  withBuff,
  withDebuff,
  tankCycle,
  learned,
  meets,
} from '../src/engine.ts'
import { roleFor, advise, prepareHero, buffers, healers } from '../src/advisor.ts'
import { parseRequest, readCode, readBuildLink, toCode, modelPrompt } from '../src/advisor-request.ts'
import { adviseParty, splitCasts } from '../src/party-advisor.ts'
import { fighterDps, planFor, reportText } from '../src/advisor-report.ts'
import { captureParty, captureSet, readSets, forAI } from '../src/sets.ts'

const member = (job, level = 80) => ({ job, level })
const request = (text) => parseRequest(text, initial, [])
const list = (...jobs) => jobs.map((job) => member(job))
const solve = (text) => advise(initial, [], request(text))
const group = (members, r = {}) => adviseParty(initial, { members, ...r }).variants[0]
function verify(result, { keep = [], free = 24, music = 12 } = {}) {
  const { build: b, roster, priorities } = result
  const pool = supportPool(roster, b) ?? {}
  const current = orderedBuffs(b)
  assert.deepEqual(
    current,
    priorities.map((p) => p.id),
  )
  const groups = current.flatMap(effectTypes)
  assert.equal(groups.length, new Set(groups).size)
  const used = slots(b)
  assert.ok(used.used <= free && used.music <= music && used.debuffs <= 4)
  assert.deepEqual(normalize(b), b)
  const dps = calculate(b).dps
  assert.ok(Number.isFinite(result.score))
  assert.equal(dps, result.dps)
  assert.ok(Math.abs((tankCycle(b, dps)?.average ?? dps) - result.average) < 1e-6)
  for (const { id, rank } of priorities) {
    assert.equal(b.buffs[id], rank)
    assert.ok(meets(b, db.effects[id].requires))
    if (keep.includes(id)) continue
    const max = db.effects[id].category === 'self' ? learned(b)[id] : pool[id]?.max
    assert.ok(max >= rank, id + ' exceeds allowed rank ' + max)
  }
}
function checkParty(plan) {
  const shared = new Set(plan.common.map((c) => c.id))
  assert.ok(plan.characters.length <= 9)
  assert.equal(shared.size, plan.common.length)
  const music = plan.common.filter((c) => db.effects[c.id].category === 'music')
  const removes = plan.common.reduce((n, c) => n + (c.removeFrom?.length ?? 0), 0)
  assert.equal(plan.actions.shared, shared.size)
  assert.equal(plan.actions.removals, removes)
  assert.equal(plan.actions.total, shared.size + plan.actions.individual + removes)
  for (const [i, c] of plan.characters.entries()) {
    verify(c.result)
    for (const cast of plan.common) {
      assert.ok(db.effects[cast.id].party)
      if (cast.removeFrom?.includes(i + 1)) {
        assert.equal(c.role, 'tank')
        assert.ok([21062, 1261, 11350, 11107].includes(cast.id))
        assert.notEqual(db.effects[cast.id].category, 'music')
        assert.ok(db.effects[cast.id].removable)
        assert.equal(c.result.build.buffs[cast.id], undefined)
      } else assert.equal(c.result.build.buffs[cast.id], cast.rank)
    }
    assert.equal(slots(c.result.build).music, music.length)
    for (const p of splitCasts(plan, i)) {
      assert.ok(!shared.has(p.id))
      assert.ok(!db.effects[p.id].party || p.locked)
    }
  }
}

test('fixed archer uses exactly named casters, real marginal DPS and one instance per rhythm', () => {
  const a = solve('У мене лучник, профіт і бішоп, SVS і BD. Придумай найкращий білд по бафах')
  assert.equal(a.compared, 1)
  const v = a.variants[0]
  assert.deepEqual(v.roster, list(98, 97, 100, 107))
  assert.equal(v.build.buffs[11307], 2)
  assert.ok(!v.build.buffs[1363])
  assert.equal(v.priorities[0].id, 11033)
  assert.ok(v.priorities[0].source.includes('Spectral Dancer'))
  assert.ok(v.priorities[0].source.includes('Sword Muse'))
  assert.equal(v.average.toFixed(1), '2125.2')
  for (const p of v.priorities)
    assert.ok(Math.abs(v.average - averageDps(withBuff(v.build, p.id, 0)) - p.gain) < 1e-6)
  verify(v)
})

test('one healer plus one buffer with both named bards compares all nine and surfaces each buffer', () => {
  const a = solve(
    'Лучник 78, BD, SVS, один хіл і один якийсь бафер, типу варк, ПП чи ще якийсь, до чотирьох сапортів',
  )
  assert.equal(a.compared, 9)
  assert.deepEqual(a.variants[0].roster, list(107, 100, 105, 98))
  assert.equal(a.variants[0].average.toFixed(1), '2125.2')
  assert.deepEqual(a.variants[1].roster, list(107, 100, 105, 116))
  assert.equal(a.variants[0].average, a.variants[1].average)
  assert.equal(new Set(a.variants.map((v) => v.roster.find((s) => buffers.includes(s.job)).job)).size, 3)
  for (const v of a.variants) {
    assert.equal(v.roster.length, 4)
    assert.equal(v.roster.filter((s) => healers.includes(s.job)).length, 1)
    assert.equal(v.roster.filter((s) => buffers.includes(s.job)).length, 1)
    verify(v)
  }
  const restricted = solve('Лучник, БД, СвС, один хіл і один бафер, варк або ПП')
  assert.equal(restricted.compared, 6)
  assert.ok(restricted.variants.every((v) => !v.roster.some((s) => s.job === 115)))
  assert.ok(restricted.variants.every((v, i, arr) => !i || v.score <= arr[i - 1].score))
  assert.ok(
    solve('Лучник 78, до 4 сапортів, 1 хіл').variants[0].roster.some((m) => !healers.includes(m.job)),
  )
})
test('independent support levels, learned upgrades, and no implicit level-80 override', () => {
  const early = solve('Лучник 78, варк 69 чи ПП 78')
  assert.equal(early.compared, 2)
  assert.deepEqual(early.variants[0].roster, [member(98, 78)])
  assert.ok(!early.variants[1].build.buffs[1363])
  assert.ok(solve('Лучник, варк 78').variants[0].build.buffs[1363])
  const roster = [member(116, 77), member(97, 67)]
  const r = parseRequest('Варк і бішоп', initial, roster)
  assert.deepEqual(r.team, roster)
  const only = advise(
    initial,
    roster,
    parseRequest('Лучник, вибери до 1 сапорта серед моїх', initial, roster),
  )
  assert.equal(only.compared, 2)
  assert.deepEqual(only.variants[0].roster, [member(116, 77)])
  assert.equal(solve('Лучник, ПП 1').variants[0].priorities.length, 0)
  const merged = advise(initial, [], readCode('ADEN1 {"team":[98],"require":["Focus","Death Whisper"]}'))
    .variants[0]
  assert.equal(merged.priorities[0].id, 11004)
  assert.equal(merged.priorities.filter((p) => p.locked).length, 1)
})

test('tank values HP, CP, MP, defence over attack and chooses shield instead of might', () => {
  const r = request('Танк у паті, HP, СP, MP, PDF, ПП, овер, СвС і бішоп')
  assert.deepEqual(r.focus, ['hp', 'cp', 'mp', 'pdef'])
  const v = advise(initial, [], r).variants[0]
  assert.equal(v.build.job, 90)
  assert.ok(v.build.buffs[1416] && v.build.buffs[11363] && !v.build.buffs[1389])
  assert.ok(!v.build.buffs[1388] && !v.build.buffs[1062] && !v.build.buffs[1261])
  assert.ok([11005, 11025].includes(v.priorities[0].id))
  assert.ok(v.priorities.slice(0, 6).some((p) => p.id === 1416))
  assert.ok(!v.build.buffs[11033])
  verify(v)
})
test('magic, healer and support goals use appropriate equipment and cast bonuses', () => {
  const mage = solve('Маг вогню 78, ЕЕ, варк, ПП, БД').variants[0]
  assert.equal(mage.build.spell, 1230)
  assert.equal(mage.priorities[0].id, 11002)
  assert.equal(mage.build.buffs[1303], 3)
  assert.ok(!mage.build.buffs[11033])
  verify(mage)
  for (const job of [97, 105, 112, 98, 116]) {
    const v = advise(initial, list(104, 98, 107), { job }).variants[0]
    assert.ok(v.priorities.some((p) => p.reason.includes('Швидкість магії')))
    assert.ok(!v.build.buffs[11033])
    assert.equal(roleFor(job), healers.includes(job) ? 'healer' : 'support')
  }
  assert.equal(roleFor(106), 'tank')
})
test('a summoner is ranked by the damage of the servitor', () => {
  const v = solve('Сумонер 78, ПП, варк, БД').variants[0]
  assert.equal(v.build.job, 96)
  assert.equal(v.build.spell, 1276)
  // His own Final Servitor is there without "селфи" and beats the prophecies.
  assert.ok(v.build.buffs[1349])
  assert.ok(!v.build.buffs[1355])
  assert.ok(v.dps > v.baseAverage * 5)
  assert.equal(prepareHero(initial, { job: 96, level: 78, role: 'support' }).spell, 0)
  verify(v)
})
test('keeps ordered active buffs, respects open slots, toggles and both debuff actors', () => {
  const b = withDebuff(withDebuff(withBuff(initial, 1356, 1), 1358, 1, 'player'), 122, 10, 'target')
  const copy = structuredClone(b)
  const r = request('Лучник 78, варк, ПП, СвС, 2 вільні слоти, 1 ритм, селфи')
  const v = advise(b, [], r).variants[0]
  assert.deepEqual(b, copy)
  assert.equal(v.priorities[0].id, 1356)
  assert.ok(v.priorities[0].locked)
  assert.equal(slots(v.build).used, 3)
  assert.equal(slots(v.build).music, 1)
  assert.ok(!v.build.buffs[1363] && !v.build.buffs[11011] && !v.build.buffs[11001])
  assert.deepEqual(v.build.debuffs, b.debuffs)
  assert.ok(v.priorities.some((p) => db.effects[p.id].toggle))
  verify(v, { free: 3, music: 1 })
  const zero = advise(b, list(116, 100), { free: 0, music: 0, keep: true }).variants[0]
  assert.deepEqual(zero.build, withBuff(b, 11106, 3))
  assert.equal(slots(zero.build).music, 0)
  assert.ok(zero.notes.some((n) => n.includes('недоступна')))
})
test('strict constraints do not silently remove a requirement or reintroduce a mass variant', () => {
  const v = solve('Лучник 78, ПП і овер, без берса, тільки 3 бафи').variants[0]
  assert.ok(!v.priorities.some((p) => db.effects[p.id].group === 'BERSERKER'))
  assert.equal(slots(v.build).used, 3)
  assert.throws(() => advise(initial, list(98), { require: [1363] }), /обов’язкові/)
  assert.throws(() => advise(initial, list(98, 116), { require: [1363, 1356] }), /обов’язкові/)
  assert.throws(() => advise(initial, list(98), { require: [1388], free: 0 }), /обов’язкові/)
  assert.throws(() => advise(initial, list(98), { require: [1388, 1389] }), /обов’язкові/)
  assert.throws(
    () => advise(initial, [], { mode: 'search', team: list(100, 107), healer: true, limit: 2 }),
    /ліміт/,
  )
  assert.throws(() => advise(withBuff(initial, 1062, 2), list(98), { exclude: [1062] }), /Заборонений/)
})
test('all classes have usable templates through class changes, level and equipment limits', () => {
  for (let job = 88; job <= 118; job++)
    for (const level of [1, 19, 20, 39, 40, 51, 52, 61, 75, 76, 80]) {
      const b = prepareHero(initial, { job, level }, true)
      const calc = calculate(b)
      assert.ok(!calc.penalty, job + ' at ' + level)
      assert.ok(Number.isFinite(calc.dps))
    }
  for (const level of [19, 39, 40, 67, 68, 74, 75, 78, 80]) {
    const team = [90, 99, 106, 116, 100].map((j) => member(j, level))
    verify(advise(initial, team, { free: 8, music: 4, keep: false }).variants[0], { free: 8, music: 4 })
  }
})

test('mixed party shares mass casts and gets targeted choices for physical, defensive and magic roles', () => {
  const r = request('Пачка, паладин 78, лучник 78, маг вітру 78, ПП 80, бішоп 80, БД 78')
  assert.equal(r.members.length, 6)
  assert.ok(!r.focus)
  const report = planFor(initial, [], r)
  assert.equal(report.compared, 1)
  const p = report.variants[0]
  checkParty(p)
  const [tank, archer, mage, pp, healer, bard] = p.characters
  assert.deepEqual(
    [tank, archer, mage, pp, healer, bard].map((c) => c.role),
    ['tank', 'damage', 'damage', 'support', 'healer', 'support'],
  )
  assert.equal(mage.result.build.spell, 1239)
  assert.ok(tank.result.build.buffs[1389] && !tank.result.build.buffs[1388])
  assert.ok(archer.result.build.buffs[1388] && !archer.result.build.buffs[1389])
  assert.ok(!tank.result.build.buffs[21062] && archer.result.build.buffs[21062])
  assert.deepEqual(p.common.find((c) => c.id === 21062).removeFrom, [1])
  assert.ok(p.common.some((c) => c.id === 31005))
  assert.ok(p.common.some((c) => c.id === 11033))
  assert.ok(!p.common.some((c) => c.id === 21388 || c.id === 21389))
  assert.match(reportText(report), /На всю пачку.*\n.*Mass/)
  assert.match(reportText(report), /Окремо на персонажа/)
})
test('reconsiders weak single buffs, handles one elemental rhythm, one knight aura, and same-job recipients', () => {
  const p = group(list(92, 92, 90, 99, 106, 97, 116, 100, 107))
  checkParty(p)
  assert.equal(p.characters.length, 9)
  assert.equal(p.common.filter((c) => db.effects[c.id].group === 'SONG_OF_ELEMENTAL').length, 1)
  assert.equal(p.common.filter((c) => db.effects[c.id].group === 'KNIGHT_AURA').length, 1)
  assert.equal(p.common.find((c) => c.id === 11014).rank, 11)
  assert.ok(p.characters.every((c) => !c.result.build.buffs[11004]))
  assert.ok(p.common.every((c) => c.id !== 11054))
  assert.deepEqual(p.characters[0].result.build, p.characters[1].result.build)
  const low = group([member(92), member(100, 40), member(107, 80), member(90, 67)])
  checkParty(low)
  assert.ok(!low.common.some((p) => p.id === 11051))
  assert.equal(low.common.find((p) => p.id === 11033).source, 'Spectral Dancer')
})
test('two simultaneous berserker casts preserve roles, saved instructions and final defence', () => {
  const r = request('Конста, два лучники 78, танк 78, ПП 78, БД 78, з берцем')
  assert.deepEqual(r.require, [1062])
  const report = planFor(initial, [], r)
  const p = report.variants[0]
  checkParty(p)
  assert.ok(p.common.some((c) => c.id === 11033))
  assert.deepEqual(p.common.find((c) => c.id === 21062).removeFrom, [3])
  assert.deepEqual(p.common.find((c) => c.id === 11107).removeFrom, [3])
  assert.equal(p.actions.removals, 2)
  for (const [i, c] of p.characters.entries()) {
    assert.equal(c.result.build.buffs[21062], i === 2 ? undefined : 5)
    assert.ok(!c.result.build.buffs[1062])
    assert.ok(!c.result.priorities.some((x) => x.id === 21062 && i === 2))
  }
  const text = reportText(report, 0, true)
  assert.match(text, /Танк №3 .*зняти Mass Berserker Spirit 5.*−8% P.Def та −16% M.Def/)
  const items = readSets(JSON.stringify(captureParty(p, [])))
  assert.deepEqual(items[2].party.remove, [
    { id: 21062, rank: 5 },
    { id: 11107, rank: 3 },
  ])
  assert.equal(items[0].party.remove, undefined)
  assert.match(forAI(items), /зняти Mass Berserker Spirit 5/)
  items[2].party.remove = [{ id: 11033, rank: 7 }]
  assert.throws(() => readSets(JSON.stringify(items)))
})
test('party-only rage lands on the tank even in the first seat and never lets a bard drop music', () => {
  const p = group(list(90, 92, 92, 115, 107), { goal: 'dps' })
  checkParty(p)
  assert.deepEqual(p.common.find((c) => c.id === 1261).removeFrom, [1])
  assert.deepEqual(p.common.find((c) => c.id === 11107).removeFrom, [1])
  assert.equal(p.actions.removals, 2)
  assert.ok(!p.characters[0].result.build.buffs[1261])
  assert.ok(p.characters.slice(1).every((c) => c.result.build.buffs[1261] === 5))
  assert.ok(p.common.some((c) => c.id === 11033))
  assert.ok(
    db.support
      .filter((id) => db.effects[id].category === 'music')
      .every((id) => db.effects[id].party && !db.effects[id].removable),
  )
  const blocked = group([{ ...member(90), free: 0 }, ...list(92, 92, 115, 107)], { goal: 'dps' })
  assert.ok(blocked.characters.every((c) => !c.result.build.buffs[1261]))
  assert.equal(blocked.actions.removals, 1)
  assert.deepEqual(blocked.common.find((p) => p.id === 11107).removeFrom, [1])
})
test('only tanks remove Berserker, a lone DD gets a single cast, all restrictions still apply', () => {
  const one = group(list(90, 92, 98))
  assert.equal(one.characters[1].result.build.buffs[1062], 5)
  assert.ok(!one.common.some((p) => p.id === 21062))
  assert.equal(one.actions.removals, 0)
  const mixed = group(
    [{ ...member(90), role: 'damage' }, { ...member(92), role: 'tank' }, ...list(92, 90, 92, 98)],
    { require: [1062] },
  )
  assert.deepEqual(mixed.common.find((c) => c.id === 21062).removeFrom, [2, 4])
  assert.equal(mixed.characters[0].result.build.buffs[21062], 5)
  assert.equal(mixed.actions.removals, 2)
  checkParty(mixed)
  const ban = group(list(90, 92, 92, 98, 115), { exclude: [1062] })
  assert.equal(ban.actions.removals, 0)
  assert.ok(
    ban.characters.every(
      (c) => !c.result.priorities.some((p) => db.effects[p.id].group === 'BERSERKER'),
    ),
  )
  const scarce = group([{ ...member(90), free: 0 }, ...list(92, 92, 98)])
  assert.ok(scarce.characters.slice(1, 3).every((c) => c.result.build.buffs[1062] === 5))
  assert.ok(!scarce.common.some((c) => c.id === 21062))
})
test('locked music must be shared at the same rank or the party cannot be performed', () => {
  const saved = withBuff(initial, 11033, 7)
  const p = adviseParty(saved, { members: list(92, 92, 107), keep: true }).variants[0]
  assert.ok(p.common.some((c) => c.id === 11033 && c.rank === 7))
  assert.ok(p.characters.every((c) => c.result.build.buffs[11033] === 7))
  assert.throws(() => adviseParty(saved, { members: list(92, 92, 98), keep: true }), /однакову музику/)
  assert.throws(
    () =>
      adviseParty(saved, {
        members: [member(92), { ...member(92), music: 0 }, member(107)],
        keep: true,
      }),
    /однакову музику/,
  )
})
test('pasted links accept the validated build schema and reject malformed or unrelated input', () => {
  const code = 'ADEN1 {"members":[[92,40],[97,40]]}'
  const result = readCode(code)
  const hash = '#build=' + encodeURIComponent(code)
  for (const text of [code, hash, 'http://127.0.0.1:8798/' + hash]) {
    assert.deepEqual(readBuildLink(text), result)
    assert.deepEqual(parseRequest(text, initial, []), result)
  }
  for (const bad of [
    'https://example.com/',
    'javascript:alert(1)' + hash,
    '#build=%',
    '#build=' + encodeURIComponent('ADEN1 {"cmd":"test"}'),
    '#build=' + 'x'.repeat(18001),
  ])
    assert.throws(() => readBuildLink(bad))
})
test('scarce slots and party-only skills never create a fictional selective cast', () => {
  const p = group([
    { ...member(92), music: 1, free: 2 },
    { ...member(90), weight: 3, music: 1, free: 1 },
    ...list(116, 107, 105),
  ])
  checkParty(p)
  assert.ok(p.common.filter((p) => db.effects[p.id].category === 'music').length <= 1)
  assert.ok(
    p.common.filter((p) => db.effects[p.id].category !== 'music' && !takesNoSlot(db.effects[p.id]))
      .length <= 1,
  )
  verify(p.characters[0].result, { music: 1, free: 2 })
  verify(p.characters[1].result, { music: 1, free: 1 })
  const notEnough = group([{ ...member(92), music: 0, free: 0 }, member(116), member(107)])
  assert.deepEqual(
    notEnough.common.map((p) => p.id),
    [11107],
  )
  assert.deepEqual(
    notEnough.characters[0].result.priorities.map((p) => p.id),
    [11107],
  )
  const requested = group(list(92, 94, 107, 98), { require: [11033, 1389] })
  assert.ok(requested.common.some((c) => c.id === 21389))
  assert.ok(requested.characters.every((c) => c.result.priorities.slice(0, 2).every((p) => p.locked)))
  assert.throws(() => group(list(92, 94, 107, 98), { require: [1363] }), /обов’язкові/)
})
test('fighter DPS compares the same attackers, weights change common buffs without multiplying their DPS', () => {
  const r = request('Пак, 2 лучники 78, танк 76, БД 77, ЕЕ 80, варк 80')
  r.music = 1
  const base = adviseParty(initial, r).variants[0]
  const d = fighterDps(base)
  assert.equal(d.count, 2)
  assert.equal(d.before, calculate(initial).dps * 2)
  assert.equal(d.after, base.characters[0].result.average + base.characters[1].result.average)
  assert.equal(d.gain, d.after - d.before)
  assert.ok(base.common.some((c) => c.id === 11032))
  r.members[0].weight = r.members[1].weight = 3
  const focus = adviseParty(initial, r).variants[0]
  const next = fighterDps(focus)
  assert.equal(next.count, 2)
  assert.equal(next.before, d.before)
  assert.equal(next.after, focus.characters[0].result.average * 2)
  assert.ok(next.after > d.after)
  assert.ok(focus.common.some((c) => c.id === 11033))
  assert.equal(fighterDps(group(list(90, 98, 97))), undefined)
  const saved = withBuff(initial, 1356, 1)
  const kept = adviseParty(initial, { members: [member(92, saved.level), member(98)], keep: true }, [
    saved,
  ]).variants[0]
  assert.equal(fighterDps(kept).before, calculate(saved).dps)
})
test('repeated classes and optional supporters all count toward nine, a named profession is not added twice', () => {
  const r = request('Пак, два лучники 78, танк 76, БД 77, добери до 2 сапортів, один хіл')
  assert.deepEqual(
    r.members.map((m) => m.job),
    [92, 92, 90, 107],
  )
  const a = adviseParty(initial, r)
  assert.equal(a.compared, 27)
  for (const p of a.variants) {
    assert.equal(p.characters.length, 6)
    assert.ok(!p.extra.some((s) => s.job === 107))
    assert.equal(p.extra.filter((s) => healers.includes(s.job)).length, 1)
    checkParty(p)
  }
  const big = adviseParty(initial, {
    members: list(92, 92, 90, 103, 113, 114, 100, 97),
    mode: 'search',
    limit: 4,
    healer: true,
  })
  assert.ok(big.variants.every((p) => p.characters.length <= 9))
  assert.throws(() => group(list(92, 92, 90, 103, 113, 114, 100, 97, 98, 116)), /дев’яти/)
})
test('saved party is one snapshot of distinct ordered, editable builds and selected equipment', () => {
  const original = captureSet({ ...initial, enchant: 12 }, [], [])
  const r = request('Пачка, лучник 78, БД 78, СвС 78, варк 80')
  const p = adviseParty(initial, r, [original.build]).variants[0]
  assert.equal(p.characters[0].result.build.enchant, 12)
  assert.equal(p.characters[1].result.build.enchant, 3)
  const items = readSets(JSON.stringify(captureParty(p, [original])))
  assert.deepEqual(items[0], original)
  assert.equal(items.length, 5)
  assert.equal(new Set(items.map((i) => i.id)).size, 5)
  assert.ok(items.slice(1).every((i) => i.party.id === 1))
  assert.deepEqual(
    items.slice(1).map((i) => i.party.position),
    [0, 1, 2, 3],
  )
  assert.deepEqual(
    items[1].build.buffOrder,
    p.characters[0].result.priorities.map((p) => p.id),
  )
  assert.equal(captureParty(p, items).at(-1).party.id, 2)
})

test('compact chat requests accept only validated game data and survive a round trip', () => {
  const r = readCode(
    'ADEN1 {"members":[[90,78,"tank",3],{"job":92,"level":78,"focus":["hp"],"music":2},[98,78]],"mode":"fixed"}',
  )
  assert.deepEqual(readCode(toCode(r)), r)
  assert.equal(r.members[0].weight, 3)
  const solo = readCode(
    '{"job":92,"role":"damage","team":[107,100,[98,76]],"require":["Greater Might"]}',
  )
  assert.equal(solo.mode, 'fixed')
  assert.equal(solo.team[2].level, 76)
  assert.deepEqual(solo.require, [1388])
  const prompt = modelPrompt('Лучник 78', initial, list(98))
  assert.ok(prompt.length < 2600 && !prompt.includes('data:image') && !prompt.includes('server.json'))
  for (const invalid of [
    'ADEN1 {"role":"unknown"}',
    '{}',
    '{"members":[[92,999]]}',
    '{"members":[[92,76,"x"]]}',
    '{"members":[[92,78,"tank",4]]}',
    '{"members":[{"job":92,"level":78,"command":"hi"}]}',
    '{"team":[5]}',
    '{"team":[98,98]}',
    '{"team":[[98,0]]}',
    '{"level":81}',
    '{"free":25}',
    '{"music":13}',
    '{"keep":"true"}',
    '{"exclude":[11054]}',
    '{"require":[1363],"exclude":[1363]}',
    '{"limit":5}',
    '{"focus":["__proto__"]}',
    '{"__proto__":{"x":1}}',
    '{"job":92,"url":"http://example.com/"}',
    '{"command":"open"}',
    'не код',
    '{"error":"Якого рівня персонаж?"}',
  ])
    assert.throws(() => readCode(invalid), invalid)
  assert.throws(() => request('не зрозуміло, кого взяти'), /Не вдалося/)
  assert.throws(() => request('Лучник без невідомого ефекту'), /виключити/)
})

test('a party shares the target and exports roles together, including a saved character with personal debuffs', () => {
  const r = readCode('ADEN1 {"members":[[90,78,"tank",3],[92,78],[98,78],[107,78]]}')
  const leader = withDebuff(
    { ...initial, target: 0, custom: { ...initial.custom, pDef: 765 } },
    122,
    6,
    'target',
  )
  const saved = withDebuff(withDebuff({ ...initial, enchant: 10 }, 115, 3, 'player'), 1359, 1, 'target')
  const p = adviseParty(leader, r, [undefined, saved]).variants[0]
  const archer = p.characters[1].result.build
  assert.equal(archer.target, 0)
  assert.equal(archer.custom.pDef, 765)
  assert.equal(archer.enchant, 10)
  assert.deepEqual(
    archer.debuffs.map((d) => d.id),
    [122, 115],
  )
  const library = captureParty(p, [])
  const text = forAI(library)
  assert.match(text, /одночасні учасники/)
  assert.match(text, /Пачка 1 · Учасник 1 · Роль — Танк · Пріоритет ×3/)
  assert.doesNotMatch(text, /Коли підходять кілька прикладів/)
  const broken = structuredClone(library)
  broken[1].party.member.job = 98
  assert.throws(() => readSets(JSON.stringify(broken)), /Invalid party member/)
  const full = withDebuff(
    withDebuff(withDebuff(leader, 1359, 1, 'target'), 115, 3, 'target'),
    11054,
    1,
    'target',
  )
  assert.throws(() => adviseParty(full, r, [undefined, saved]), /понад чотири/)
})
test('party compares alternatives as candidates for the requested roles and respects separate levels', () => {
  const r = request('Пак, 2 лучники 78, танк 77, БД, СвС, один хіл 76 і один бафер, варк 77 чи ПП 78')
  assert.equal(r.limit, 2)
  assert.deepEqual(
    r.members.map((m) => m.job),
    [92, 92, 90, 107, 100],
  )
  assert.deepEqual(r.candidates, [
    member(97, 76),
    member(105, 76),
    member(112, 76),
    member(116, 77),
    member(98, 78),
  ])
  const a = adviseParty(initial, r)
  assert.equal(a.compared, 6)
  for (const p of a.variants) {
    assert.equal(p.characters.length, 7)
    assert.ok(p.extra.some((s) => s.level === 76 && healers.includes(s.job)))
    assert.ok(p.extra.some((s) => (s.level === 77 && s.job === 116) || (s.job === 98 && s.level === 78)))
    const hasWarcryer = p.extra.some((s) => s.job === 116)
    assert.ok(
      p.characters.every(
        (c) => hasWarcryer || (!c.result.build.buffs[1363] && !c.result.build.buffs[11355]),
      ),
    )
    if (hasWarcryer)
      assert.ok(
        p.characters.some((c) => (c.result.build.buffs[1363] ?? c.result.build.buffs[11355]) === 2),
      )
    checkParty(p)
  }
  const dual = request('Пачка, паладин 78, бішоп 76 чи ЕЕ 79, варк 77 або ПП 78')
  assert.equal(adviseParty(initial, dual).compared, 4)
  const fixed = request('Пак, лучник, варк і ПП, бішоп і ЕЕ')
  assert.equal(fixed.mode, 'fixed')
  assert.equal(fixed.members.length, 5)
  assert.equal(solve('Лучник 78, БД, СвС, бішоп 76 чи ЕЕ 79, варк 77 або ПП 78').compared, 4)
})
test('open party roles do not occupy extra seats or exceed the available character list', () => {
  const r = request('Пак, лучник 78, танк 78, БД 78, СвС 78, один хіл і один бафер')
  const a = adviseParty(initial, r)
  assert.equal(a.compared, 9)
  assert.ok(a.variants.every((p) => p.characters.length === 6 && p.extra.length === 2))
  const roster = [member(116, 77), member(97, 68), member(107, 77)]
  const limited = parseRequest('Пак, паладин 77, дестр 76, хіл і бафер з моїх', initial, roster)
  const v = adviseParty(initial, limited)
  assert.equal(v.compared, 1)
  assert.deepEqual(v.variants[0].extra, roster.slice(0, 2))
  const add = parseRequest('Варк 77 чи ПП 78', initial, [], true)
  assert.equal(add.members, undefined)
  assert.equal(add.limit, 1)
  assert.deepEqual(add.candidates, [member(116, 77), member(98, 78)])
  assert.throws(() => request('Пак, один хіл і один бафер'), /бійців/)
})

test('party DPS is a separate goal that changes actual casts before ranking lineups', () => {
  const query = 'Пак, 2 лучники 78, танк 76, БД 77, добери до 2 сапортів, один хіл'
  const base = request(query)
  const balanced = adviseParty(initial, base).variants[0]
  assert.deepEqual(balanced.extra, list(105, 98))
  assert.deepEqual(balanced.common.find((p) => p.id === 11107).removeFrom, [3])
  assert.equal(fighterDps(balanced).after.toFixed(1), '4741.1')
  // Before Lu4 the default party chose different lineups. With one rhythm
  // left, a defensive song and a critical song still compete for that slot.
  const music = (goal) => adviseParty(initial, { ...base, music: 1, goal }).variants[0]
  assert.ok(music('balanced').common.some((c) => c.id === 11032))
  assert.ok(music('dps').common.some((c) => c.id === 11033))
  assert.ok(fighterDps(music('dps')).after > fighterDps(music('balanced')).after)
  const r = request('$dps ' + query + ', максимум DPS')
  assert.equal(r.goal, 'dps')
  assert.deepEqual(r, readCode(toCode(r)))
  const report = planFor(initial, [], r)
  const p = report.variants[0]
  assert.equal(report.compared, 27)
  assert.deepEqual(p.extra, list(105, 98))
  assert.equal(p.fighterDamage.toFixed(1), '4741.1')
  assert.ok(
    p.characters
      .slice(0, 2)
      .every((c) => c.result.build.buffs[1062] === 5 && c.result.build.buffs[1388]),
  )
  assert.deepEqual(p.common.find((c) => c.id === 11107).removeFrom, [3])
  assert.equal(p.characters[2].result.build.buffs[1062], undefined)
  const warcryer = report.variants[1]
  assert.deepEqual(warcryer.extra, list(105, 116))
  assert.equal(warcryer.fighterDamage, p.fighterDamage)
  assert.ok(warcryer.common.some((c) => c.id === 11350 && c.rank === 5 && c.dpsGain > 0))
  assert.equal(p.characters[0].role, 'damage')
  assert.equal(p.characters[2].role, 'tank')
  assert.match(reportText(report), /Максимум DPS бійців/)
  assert.match(reportText(report), /Eva's Saint 80, Doom Cryer 80 · 4\s741,1 DPS бійців/)
  for (const [index, v] of report.variants.entries()) {
    checkParty(v)
    assert.ok(Math.abs(v.fighterDamage - fighterDps(v).after) < 1e-6)
    if (index) assert.ok(v.fighterDamage <= report.variants[index - 1].fighterDamage)
  }
  const saved = readSets(JSON.stringify(captureParty(p, [])))
  assert.ok(saved.every((i) => i.party.goal === 'dps'))
  assert.throws(() => readCode('ADEN1 {"members":[[90,78]],"goal":"invalid"}'), /мету/)
  assert.throws(() => adviseParty(initial, { members: list(90, 98, 97), goal: 'dps' }), /Шкода/)
  assert.equal(parseRequest('максимум дпс', initial, [], true).goal, 'dps')
  assert.equal(request('/dps ' + query + ', максимальна шкода').goal, 'dps')
  assert.equal(request(query + ', баланс').goal, 'balanced')
  assert.equal(request('Лучник, ПП, максимум DPS').role, 'damage')
  const constrained = adviseParty(initial, { ...r, require: [1391] }).variants[0]
  assert.ok(constrained.common.some((c) => c.id === 1391))
  assert.ok(constrained.fighterDamage < p.fighterDamage)
})
