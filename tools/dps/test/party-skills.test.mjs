import test from 'node:test'
import assert from 'node:assert/strict'
import {
  db,
  initial,
  calculate,
  operations,
  orderedBuffs,
  preset,
  withBuff,
  withDebuff,
  supportPool,
  supportJobs,
  fitSupport,
  slots,
  suggest,
  normalize,
  overlaps,
  ownTankSkills,
  tankCycle,
  legacySkills,
  supportChanges,
} from '../src/engine.ts'
import { description, effectNote } from '../src/format.ts'
import { captureSet, readSets, forAI } from '../src/sets.ts'

const caster = (job, level = 80) => ({ job, level })
const spells = (job, level) => supportPool([caster(job, level)])
const close = (a, b) => assert.ok(Math.abs(a - b) < 1e-8, a + ' ≠ ' + b)

test('the server has 40 combined spells and 51 mass variants with distinct MP and ore costs', () => {
  const pairs = db.support.filter((id) => db.effects[id].pair)
  const mass = db.support.filter((id) => db.effects[id].massOf)
  assert.equal(pairs.length, 40)
  assert.equal(pairs.filter((i) => db.effects[i].category === 'music').length, 14)
  assert.equal(mass.length, 51)
  for (const id of mass) {
    const e = db.effects[id],
      base = db.effects[e.massOf]
    assert.equal(e.max, base.max)
    assert.equal(e.group, base.group)
    assert.deepEqual(
      e.mp,
      base.mp.map((cost) => ([21355, 21356, 21357, 31305, 31307].includes(id) ? 3 * cost : 2 * cost)),
    )
    if ([21355, 21356, 21357, 31307].includes(id)) {
      assert.deepEqual(base.ore, [5, 10])
      assert.deepEqual(e.ore, [25, 50])
    }
    assert.deepEqual(e.mods, base.mods)
    assert.deepEqual(e.details, base.details)
    assert.ok(db.icons[id] && db.icons[base.id])
  }
  assert.match(effectNote(11024, 7), /На групу й клан.*240 MP/)
  assert.match(effectNote(11033, 7), /Базово 60 MP.*Song of Hunter \+ Dance of Fire/)
  assert.match(description(initial, 11039, 3), /Опір вогню \+20%/)
})

test('optional upgrades keep unrelated ranks and prefer a matching single, mass, chant or clan skill', () => {
  for (const old of legacySkills) {
    const current = preset(initial, [old])
    const replacement = supportChanges(current, null).get(old)
    assert.ok(replacement && db.effects[replacement.id].pair, db.effects[old].name)
    assert.ok(fitSupport(current, null).buffs[replacement.id])
  }
  for (const [from, to] of [
    [1086, 11003],
    [21077, 31004],
    [1251, 11013],
    [1364, 11024],
    [21010, 31001],
  ]) {
    const current = preset(initial, [4699, from, 1363])
    const updated = fitSupport(current, null)
    assert.deepEqual(orderedBuffs(updated), [4699, to, 1363])
    assert.equal(updated.buffs[4699], current.buffs[4699])
    assert.equal(fitSupport(updated, null), updated)
  }
})

test('only the first elemental ward survives upgrades and the exported example keeps its priority', () => {
  const before = preset(initial, [307, 270, 277, 306, 308, 310, 1363])
  for (const pool of [null, supportPool([caster(100), caster(116)])]) {
    const after = fitSupport(before, pool)
    assert.deepEqual(orderedBuffs(after), [11038, 11040, 1363])
    assert.equal(supportChanges(before, pool).get(270), null)
  }
  const example = captureSet(before, [], [])
  const text = forAI([example])
  assert.match(text, /Dance of Aqua Guard .*Заміна на сервері — Cyclonic Rhythm/)
  assert.match(text, /Song of Invocation .*Поступається місцем/)
  assert.deepEqual(example.build, before)
  const mixed = preset(initial, [21077, 1242, 1363])
  assert.deepEqual(orderedBuffs(fitSupport(mixed, null)), [31004, 1363])
})

test('Bladedancer keeps Dance of Fire before 44, then learns the first two ranks of Rhythm of Critical', () => {
  const old = preset(initial, [274])
  for (const level of [40, 42, 43]) assert.equal(fitSupport(old, spells(107, level)), old)
  for (const [level, rank] of [
    [44, 1],
    [48, 2],
  ]) {
    const pool = spells(107, level)
    assert.equal(pool[274], undefined)
    assert.deepEqual(fitSupport(old, pool).buffs, { 11033: rank })
  }
})

test('a saved Magic Barrier alone resolves to the combined spell of each available profession', () => {
  const original = preset(initial, [1036])
  for (const [job, id, rank] of [
    [98, 11002, 11],
    [116, 11012, 11],
    [115, 11022, 7],
  ]) {
    const upgraded = fitSupport(original, spells(job))
    assert.deepEqual(upgraded.buffs, { [id]: rank })
    assert.match(description(upgraded, id, rank), /Маг. атака \+75%.*Маг. захист \+30%/)
  }
})

test('the book redirects both halves, mass twins and inherited orc chants only once learned', () => {
  assert.equal(spells(98, 6)[11001], undefined)
  assert.equal(spells(98, 7)[11001].max, 1)
  assert.equal(spells(98, 19)[31001], undefined)
  assert.equal(spells(98, 20)[31001].max, 2)
  for (const old of [1068, 1040, 21068, 21040, 1086, 1268, 1077, 1242])
    assert.equal(spells(98)[old], undefined)
  for (let i = 11001; i <= 11007; i++) {
    const mass = i + 20000
    assert.equal(db.effects[mass].massOf, i)
    assert.deepEqual(spells(98)[mass], spells(98)[i])
    assert.equal(db.effects[i].duration, 1200)
    assert.equal(db.effects[mass].party, true)
    for (let rank = 1; rank <= db.effects[i].max; rank++) {
      assert.equal(description(initial, i, rank), description(initial, mass, rank))
      const single = withBuff(initial, i, rank)
      const group = withBuff(single, mass, rank)
      assert.deepEqual(orderedBuffs(group), [mass])
      close(calculate(single).dps, calculate(group).dps)
    }
  }
  assert.equal(spells(105)[11003], undefined)
  assert.equal(spells(105)[11005], undefined)
  assert.equal(spells(112)[11006], undefined)
  assert.equal(spells(116)[21010], undefined)
  assert.equal(spells(115)[21010], undefined)
  assert.deepEqual(fitSupport(preset(initial, [21010]), spells(116)).buffOrder, [11011])
  assert.equal(spells(115, 39)[11012].max, 4)
  assert.equal(spells(115, 40)[11012], undefined)
  assert.equal(spells(115, 40)[11022].max, 1)
  assert.equal(spells(115, 41)[11011].max, 5)
  assert.equal(spells(115, 42)[11021].max, 1)
  assert.equal(spells(115, 42)[11011], undefined)
  assert.equal(spells(115)[11026], undefined)
  assert.equal(spells(116)[11016], undefined)
  const mixed = supportPool([caster(115), caster(116)])
  assert.deepEqual(mixed[11012].sources, { 116: 11 })
  assert.deepEqual(mixed[11022].sources, { 115: 7 })
})

test('server rank tables keep the attack-speed plateau and later vampirism increases', () => {
  for (const [level, rank, rate, drain] of [
    [25, 1, 12, 5],
    [52, 7, 30, 7],
    [56, 8, 33, 7],
    [64, 9, 33, 8],
    [70, 10, 33, 9],
  ]) {
    const item = spells(116, level)[11013]
    assert.equal(item.max, rank)
    assert.equal(
      description(initial, 11013, rank),
      `Швидкість атаки +${rate}% · Вампіризм у ближньому бою +${drain}%`,
    )
  }
  const old = preset(initial, [1077, 1242, 1086, 1268, 1040, 1068, 274, 269])
  const upgraded = fitSupport(old, supportPool([caster(116), caster(97), caster(100)]))
  assert.deepEqual(orderedBuffs(upgraded), [11014, 11013, 11011, 11033])
  assert.equal(slots(upgraded).used, 3)
  assert.equal(slots(upgraded).music, 1)
  close(calculate(old).dps, calculate(upgraded).dps)
  assert.deepEqual(normalize(old), old)
})

test('upgrades preserve the earliest priority and reject old, weaker and blocked recasts', () => {
  const original = preset(initial, [1043, 1068, 1240, 1040])
  const pair = withBuff(original, 11001, 10)
  assert.deepEqual(orderedBuffs(pair), [1043, 11001, 1240])
  for (const id of [1068, 1040, 21068, 21040, 1003, 1007, 11011, 11021, 31001])
    assert.equal(withBuff(pair, id, 1), pair)
  // Pa'agrio numbers restart at 1. Compare the server's effective strength.
  const orc = withBuff(pair, 11021, 5)
  assert.equal(orc.buffs[11021], 5)
  assert.equal(withBuff(orc, 11001, 9), orc)
  const target = withDebuff(pair, 1358, 1, 'target')
  assert.equal(target.buffs[11001], 10)
  const blocked = withDebuff(target, 1358, 1, 'player')
  assert.equal(blocked.buffs[11001], undefined)
  assert.equal(withBuff(blocked, 11001, 10), blocked)
  assert.equal(withBuff(withDebuff(blocked, 1358, 0, 'player'), 11001, 10).buffs[11001], 10)
  const slow = withDebuff(withBuff(initial, 11007, 5), 1359, 1, 'player')
  assert.equal(slow.buffs[11007], undefined)
  assert.equal(withBuff(slow, 11017, 5), slow)
  const protectedHalf = withBuff(initial, 1242, 1)
  assert.equal(suggest(protectedHalf, 30).buffs[1242], 1)
})

test('both bards get the same 14 rhythms, using music slots and a single elemental ward', () => {
  for (const job of [100, 107]) {
    assert.equal(spells(job, 39)[11031], undefined)
    assert.equal(spells(job, 40)[11031].max, 1)
    assert.equal(spells(job, 42)[11032].max, 1)
    assert.equal(spells(job, 43)[11033], undefined)
    assert.equal(spells(job, 44)[11033].max, 1)
    assert.equal(spells(job, 68)[11033].max, 7)
    assert.equal(spells(job, 74)[11044], undefined)
    for (let id = 11031; id <= 11044; id++) {
      assert.equal(spells(job, 75)[id].max, db.effects[id].max)
      assert.equal(db.effects[id].category, 'music')
    }
  }
  const full = preset(initial, [269, 274, 275, 276, 271, 273, 264, 267, 272, 265, 266, 311])
  assert.equal(slots(full).music, 12)
  const upgraded = withBuff(full, 11036, 3)
  assert.equal(slots(upgraded).music, 10)
  for (const id of [272, 265, 266]) assert.equal(withBuff(upgraded, id, 1), upgraded)
  const music = preset(initial, [11037, 11038, 11039, 11044])
  assert.deepEqual(orderedBuffs(music), [11044])
  assert.equal(slots(music).used, 0)
  assert.equal(slots(music).music, 1)
  for (const id of [270, 277, 307, 308, 306, 309]) assert.equal(withBuff(music, id, 1), music)
  assert.equal(db.effects[11044].duration, 120)
  assert.equal(db.effects[11042].duration, 60)
  assert.match(description(initial, 11042, 1), /Швидкість бігу -50%/)
  assert.match(
    description(initial, 11040, 4),
    /Вампіризм у ближньому бою \+6%.*Відбиття ближніх ударів \+15%.*шкоди \+5%/,
  )
  assert.match(description(initial, 11041, 2), /Відкат магії -20%.*Витрати MP на ритми -5%/)
  assert.match(description(initial, 11043, 1), /Маг. кріт \+100%.*Відкат ритмів -10%/)
})

test('all learned ranks fit real spell limits and suggestions never duplicate a covered type', () => {
  for (const job of supportJobs)
    for (let level = 1; level <= 80; level++) {
      const pool = spells(job, level)
      for (const [id, spell] of Object.entries(pool)) {
        assert.ok(spell.max >= 1 && spell.max <= db.effects[id].max)
        for (const old of db.effects[id].pair?.replaces ?? []) assert.ok(!pool[old])
      }
    }
  for (const level of [15, 25, 40, 52, 64, 68, 75, 80])
    for (const b of [initial, { ...initial, job: 94, spell: 1230, weapon: 6608 }]) {
      const pool = supportPool(supportJobs.map((job) => caster(job, level)))
      const result = suggest(b, 30, pool)
      const ids = orderedBuffs(result)
      ids.forEach((id, index) => {
        assert.equal(result.buffs[id], pool[id].max)
        for (const peer of ids.slice(0, index)) assert.ok(!overlaps(id, peer))
      })
      assert.ok(calculate(result).dps >= calculate(b).dps)
    }
})

test('tank skills unlock at 68 and 75 and are available to the player and the party roster', () => {
  for (const [job, id] of [
    [90, 11051],
    [99, 11052],
    [106, 11053],
    [91, 11054],
  ]) {
    assert.ok(supportJobs.includes(job))
    for (const [level, rank] of [
      [67, undefined],
      [68, 1],
      [74, 1],
      [75, 2],
      [80, 2],
    ]) {
      assert.equal(spells(job, level)[id]?.max, rank)
      assert.equal(ownTankSkills(caster(job, level))[id], rank)
      assert.equal(supportPool([caster(97)], caster(job, level))[id]?.max, rank)
    }
  }
  const filled = preset(initial, [11051, ...db.support.filter((i) => !db.effects[i].tank)])
  assert.equal(slots(filled).used, 24)
  const eva = withBuff(filled, 11052, 2)
  assert.equal(eva.buffs[11051], undefined)
  assert.equal(eva.buffs[11052], 2)
  assert.equal(slots(eva).used, 24)
  const pal = { ...initial, job: 90, hp: 30, weapon: 82 }
  const angelic = preset(pal, [11051, 406])
  assert.deepEqual(orderedBuffs(angelic), [406])
  assert.equal(withBuff(angelic, 11051, 2), angelic)
  assert.deepEqual(orderedBuffs(withBuff(angelic, 11053, 1)), [406, 11053])
})

test('Flame and Spirit apply flat weapon crit or critical damage only with eligible weapons', () => {
  for (const weapon of [82, 237, 165, 6371, 6580, 306, 7577]) {
    const b = { ...initial, weapon, passives: false }
    const baseline = calculate(b).a
    const kind = db.weapons[weapon].kind
    for (const id of [11051, 11053])
      for (const rank of [1, 2]) {
        const current = calculate(withBuff(b, id, rank)).a
        assert.equal(
          current.critRate,
          baseline.critRate + (['SWORD', 'DAGGER'].includes(kind) ? (rank === 1 ? 20 : 30) : 0),
        )
        close(
          current.critDmg,
          baseline.critDmg * (['BLUNT', 'DUALFIST'].includes(kind) ? (rank === 1 ? 1.1 : 1.15) : 1),
        )
        close(current.pAtk, baseline.pAtk * (id === 11053 ? (rank === 1 ? 1.1 : 1.15) : 1))
        close(current.mAtk, baseline.mAtk * (id === 11053 ? (rank === 1 ? 1.2 : 1.3) : 1))
      }
  }
  const eva = description(initial, 11052, 2)
  assert.match(eva, /Опір спалюванню мани \+40%.*HP щосекунди \+30.*макс. HP \+50%/)
  assert.equal(operations(initial, 11052, 1, 'details').find((v) => v.stat === 'rEvas').value, 4)
})

test('only the active 30 s are boosted, Crusher consumes a debuff slot without adding an ally’s hit', () => {
  const base = preset(initial, [11004, 11031, 11034])
  const normal = calculate(base).dps
  for (const [rank, cooldown] of [
    [1, 300],
    [2, 180],
  ]) {
    const active = withBuff(base, 11053, rank)
    const peak = calculate(active).dps
    const cycle = tankCycle(active, peak)
    assert.ok(peak > normal)
    close(cycle.baseline, normal)
    close(cycle.average, (30 * peak + (cooldown - 30) * normal) / cooldown)
    const debuffed = withDebuff(active, 11054, rank, 'target')
    close(calculate(debuffed).dps, peak)
    assert.equal(slots(debuffed).debuffs, 1)
    assert.equal(slots(debuffed).used, 2)
    assert.equal(withBuff(active, 11054, rank), active)
    assert.match(effectNote(11054, rank), rank === 1 ? /60 MP.*2905/ : /60 MP.*4065/)
    const saved = captureSet(debuffed, [caster(106), caster(91)], [])
    const text = forAI(readSets(JSON.stringify([saved])))
    assert.match(text, /Spirit of Shillien.*Групове вміння танка/)
    assert.match(text, /середній DPS/)
    assert.match(text, /На цілі · Insane Crusher.*Опір дебафам -.*Разовий удар не входить до DPS/)
    assert.doesNotMatch(text, /undefined|NaN|Infinity/)
  }
})
