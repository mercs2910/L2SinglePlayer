import test from 'node:test'
import assert from 'node:assert/strict'
import {
  calculate,
  db,
  initial as example,
  learned,
  normalize,
  preset,
  withBuff,
  withDebuff,
  orderedBuffs,
  actualClass,
  suggest,
  slots,
  takesNoSlot,
  overlaps,
  supportJobs,
  supportPool,
  restoreSupporters,
  unavailableBuffs,
  fitSupport,
} from '../src/engine.ts'

// The server references were taken without dyes.
const initial = { ...example, tattoos: { STR: 0, DEX: 0, INT: 0, WIT: 0 } }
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
  assert.deepEqual(b.buffs, { 1253: 3, 274: 1, 1356: 2 })
  close(calculate(b).a.critDmg, 1.35 ** 2 * 1.1)
  close(calculate(withBuff(b, 1242, 1)).a.critDmg, 1.3 * 1.35 * 1.1)
  assert.equal(calculate(preset(initial, [1077, 269, 1363])).a.critRate, 500)
  assert.equal(calculate(preset(initial, [1357])).a.critDmg, 1)
  const back = calculate(preset({ ...initial, position: 'back' }, [1357]))
  assert.equal(back.a.critDmg, 1)
  assert.equal(back.a.critRate, 272)
  assert.equal(back.a.mCritPower, 1.1)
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
  assert.equal(slots(initial).max, 24)
  assert.equal(slots(preset(initial, [312, 274, 1077])).used, 1)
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

test('24 regular, 12 music and 4 debuff slots are independent, with or without passives', () => {
  // Stock Interlude effects are still valid for old builds.
  const original = db.support.filter(
    (i) => !db.effects[i].pair && !db.effects[i].massOf && !takesNoSlot(db.effects[i]),
  )
  const normal = original.filter((i) => db.effects[i].category === 'support')
  const music = original.filter((i) => db.effects[i].category === 'music')
  function check(b, n, songs, debuffs) {
    const s = slots(b)
    assert.deepEqual([s.max, s.used, s.music, s.debuffs], [24, n, songs, debuffs])
  }
  for (const passives of [true, false]) {
    const start = { ...initial, passives }
    const allBuffs = preset(start, normal)
    check(allBuffs, 24, 0, 0)
    const songs = preset(start, music)
    check(songs, 0, 12, 0)
    check(withBuff(allBuffs, 274, 1), 24, 1, 0)
    check(withBuff(songs, 1242, 3), 1, 12, 0)
    const filled = preset(start, [...normal, ...music])
    check(filled, 24, 12, 0)
    const extra = original.filter((i) => !orderedBuffs(filled).some((j) => overlaps(i, j)))
    assert.ok(extra.some((i) => music.includes(i)) && extra.some((i) => normal.includes(i)))
    for (const i of extra) assert.equal(withBuff(filled, i, 1), filled)
    const toggle = withBuff(filled, 312, 1)
    assert.equal(toggle.buffs[312], 1)
    check(toggle, 24, 12, 0)
    let b = toggle
    for (const [id, side] of [
      [122, 'target'],
      [1263, 'target'],
      [115, 'player'],
      [1206, 'player'],
    ]) {
      b = withDebuff(b, id, 1, side)
    }
    check(b, 24, 12, 4)
    assert.equal(withDebuff(b, 1337, 1, 'target'), b)
    assert.deepEqual(normalize(b), b)
    const swapped = withDebuff(b, 1382, 3, 'target')
    check(swapped, 24, 12, 4)
    assert.equal(swapped.debuffs[1].id, 1382)
    assert.equal(withDebuff(swapped, 1382, 1, 'target').debuffs[1].rank, 1)
    const free = withDebuff(swapped, 122, 0, 'target')
    check(free, 24, 12, 3)
    check(withDebuff(free, 1337, 1, 'target'), 24, 12, 4)
    assert.equal(withBuff(filled, 1242, 1).buffs[1242], 1)
  }
})
test('debuff effects apply to the correct actor, including manual defence, resistances and stacking', () => {
  const baseline = calculate(initial)
  const hex = withDebuff(initial, 122, 15, 'target')
  close(calculate(hex).target.pDef, baseline.target.pDef * 0.77)
  assert.ok(calculate(hex).dps > baseline.dps)
  close(calculate(withDebuff(initial, 122, 15, 'player')).dps, baseline.dps)
  close(calculate(withDebuff(initial, 115, 17, 'target')).dps, baseline.dps)
  const both = withDebuff(hex, 115, 17, 'player')
  assert.ok(calculate(both).a.pAtk < baseline.a.pAtk)
  close(calculate(both).target.pDef, calculate(hex).target.pDef)
  close(calculate(initial).target.pDef, baseline.target.pDef)
  const manual = { ...initial, target: 0 }
  close(calculate(withDebuff(manual, 122, 15, 'target')).target.pDef, 385)
  const mage = { ...initial, job: 94, weapon: 6608, armor: 58, spell: 1230, target: 0 }
  const gloom = withDebuff(mage, 1263, 13, 'target')
  close(calculate(gloom).target.mDef, 308)
  close(calculate(withDebuff(mage, 122, 15, 'target')).dps, calculate(mage).dps)
  assert.ok(calculate(gloom).dps > calculate(mage).dps)
  const fire = withDebuff(gloom, 1083, 17, 'target')
  assert.equal(calculate(fire).target.fireRes, -25)
  assert.ok(calculate(fire).dps > calculate(gloom).dps)
  assert.ok(calculate(withDebuff(mage, 1386, 10, 'player')).a.mAtkSpd < calculate(mage).a.mAtkSpd)
  const dual = withDebuff(withDebuff(initial, 1337, 1, 'player'), 1337, 1, 'target')
  assert.equal(dual.debuffs.length, 2)
  assert.ok(calculate(dual).a.mAtk < baseline.a.mAtk)
  assert.equal(calculate(dual).target.rEvas, baseline.target.rEvas - 6)
  const swap = withDebuff(dual, 1366, 1, 'target')
  assert.deepEqual(
    swap.debuffs.map((d) => d.id),
    [1337, 1366],
  )
  const shield = withBuff(initial, 1040, 3)
  assert.equal(withDebuff(shield, 1358, 1, 'target').buffs[1040], 3)
  const conflict = withDebuff(shield, 1358, 1, 'player')
  assert.equal(conflict.buffs[1040], undefined)
  assert.equal(withBuff(conflict, 1040, 3).debuffs.length, 0)
  assert.deepEqual(suggest(conflict, 5).debuffs, conflict.debuffs)
  assert.deepEqual(preset(both, [1242, 274]).debuffs, both.debuffs)
})
test('all selectable skills have a 32x32 PNG and all debuff ranks work on both sides', () => {
  for (const [id, e] of Object.entries(db.effects)) {
    if (e.category === 'passive') continue
    const icon = db.icons[id]
    assert.ok(icon.startsWith('data:image/png;base64,'), e.name)
    const buf = Buffer.from(icon.split(',')[1], 'base64')
    assert.equal(buf.toString('ascii', 1, 4), 'PNG')
    assert.deepEqual([buf.readUInt32BE(16), buf.readUInt32BE(20)], [32, 32])
  }
  for (const id of db.debuffs)
    for (let rank = 1; rank <= db.effects[id].max; rank++)
      for (const side of ['player', 'target'])
        for (const b of [
          initial,
          { ...initial, job: 94, weapon: 6608, armor: 58, spell: 1230, target: 0 },
        ]) {
          const r = calculate(withDebuff(b, id, rank, side))
          assert.ok(
            [r.dps, r.target.pDef, r.target.mDef, r.target.rEvas, ...Object.values(r.a)].every(
              Number.isFinite,
            ),
            db.effects[id].name,
          )
        }
})
test('v1 builds reopen with their buff ranks, while new builds keep the icon order', () => {
  const { buffOrder, debuffs, ...old } = initial
  const restored = normalize({ ...old, buffs: { 1242: 1, 274: 1 } })
  assert.deepEqual(restored.debuffs, [])
  assert.deepEqual(restored.buffs, { 1242: 1, 274: 1 })
  const b = preset(initial, [1242, 1077, 1086, 274])
  assert.deepEqual(orderedBuffs(normalize(b)), [1242, 1077, 1086, 274])
  assert.deepEqual(orderedBuffs(withBuff(b, 1242, 2)), [1242, 1077, 1086, 274])
})

const warcryer = { job: 116, level: 80 }
const bishop = { job: 97, level: 80 }
const prophet = { job: 98, level: 80 }

test('server support trees combine by skill, inherit lower professions and cap each rank', () => {
  assert.equal(supportPool([]), null)
  assert.deepEqual(supportPool([{ ...warcryer, level: 1 }]), {})
  const party = supportPool([warcryer, bishop])
  assert.deepEqual(party[11004], { max: 4, sources: { 97: 4 } }) // Improved Critical Attack from Cleric
  assert.equal(party[11001].max, 5)
  assert.equal(party[11014].max, 11)
  assert.equal(party[1363].max, 2)
  assert.equal(party[1353].max, 1)
  for (const id of [1077, 1068, 1253, 1242, 1356, 274, 269, 4699, 99, 122])
    assert.equal(party[id], undefined)
  const combined = supportPool([bishop, prophet])
  assert.deepEqual(combined[11004], { max: 11, sources: { 97: 4, 98: 11 } })
  assert.deepEqual(combined[31004], combined[11004])
  assert.deepEqual(combined, supportPool([prophet, bishop]))
  assert.deepEqual(supportPool([bishop]), supportPool([bishop, bishop]))
  assert.equal(supportPool([{ ...warcryer, level: 69 }])[1363], undefined)
  assert.equal(supportPool([{ ...warcryer, level: 70 }])[1363].max, 1)
  assert.equal(supportPool([{ ...warcryer, level: 74 }])[1413], undefined)
  assert.equal(supportPool([{ ...warcryer, level: 75 }])[1413].max, 1)
  assert.equal(supportPool([{ ...warcryer, level: 52 }])[11014].max, 7)
  assert.equal(supportPool([{ ...bishop, level: 71 }])[1353], undefined)
  assert.equal(supportPool([{ ...bishop, level: 72 }])[1353].max, 1)
  assert.deepEqual(restoreSupporters(), [])
  assert.deepEqual(
    restoreSupporters([null, {}, { job: 92 }, bishop, bishop, { job: 116, level: 900 }]),
    [bishop, warcryer],
  )
})

test('every buff has a caster, including songs, dances and the correct summoned NPC ranks', () => {
  const roster = supportJobs.map((job) => ({ job, level: db.limits.MaximumPlayerLevel }))
  const all = new Set(roster.flatMap((member) => keys(learned(member, 'gives'))))
  const every = supportPool(roster)
  assert.deepEqual(
    [...all].sort((a, b) => a - b),
    [...db.support, 11054].sort((a, b) => a - b),
  )
  for (const id of keys(every)) {
    assert.ok(every[id].max > 0 && every[id].max <= db.effects[id].max)
  }
  assert.equal(every[274], undefined)
  assert.equal(every[269], undefined)
  assert.deepEqual(every[11033].sources, { 100: 7, 107: 7 })
  assert.deepEqual(every[311].sources, { 107: 1 })
  assert.equal(actualClass({ job: 104, level: 70 }), 28)
  assert.equal(actualClass({ job: 107, level: 70 }), 34)
  for (const [job, id] of [
    [96, 4699],
    [104, 4703],
  ]) {
    for (const [level, rank] of [
      [55, undefined],
      [56, 1],
      [62, 2],
      [68, 3],
      [80, 3],
    ]) {
      assert.equal(supportPool([{ job, level }])[id]?.max, rank)
    }
  }
})

test('applying a roster merges learned replacements while preserving order, personal skills and debuffs', () => {
  const pool = supportPool([bishop])
  const build = withDebuff(preset(initial, [99, 1077, 274, 1242, 1043]), 122, 10, 'target')
  assert.deepEqual(unavailableBuffs(build, null), [])
  assert.deepEqual(unavailableBuffs(build, pool), [1077, 274, 1242])
  const fit = fitSupport(build, pool)
  assert.deepEqual(fit.buffs, { 99: 2, 11004: 4, 1043: 1 })
  assert.deepEqual(orderedBuffs(fit), [99, 11004, 1043])
  assert.deepEqual(fit.debuffs, build.debuffs)
  assert.equal(build.buffs[1077], 3)
  assert.equal(fitSupport(fit, supportPool([bishop, prophet])), fit)
  assert.deepEqual(fitSupport(build, {}).buffs, { 99: 2 })
})

test('automatic and preset choices honour available ranks and use matching chants', () => {
  const party = supportPool([warcryer, bishop])
  const kit = preset(initial, [1242, 1077, 1086, 1068, 1062, 274, 269, 1363, 4699], party)
  assert.deepEqual(kit.buffs, { 11011: 10, 11350: 5, 11013: 10, 11014: 11, 1363: 2 })
  assert.equal(suggest(initial, 30, {}), initial)
  assert.equal(suggest(initial, 30, supportPool([bishop])).buffs[11004], 4)
  const existing = withBuff(initial, 1077, 1)
  assert.equal(suggest(existing, 30, party).buffs[1077], 1)
  for (const job of supportJobs) {
    for (const level of [30, 52, 77, 80]) {
      const pool = supportPool([{ job, level }])
      const next = suggest(initial, 30, pool)
      for (const id of orderedBuffs(next)) assert.equal(next.buffs[id], pool[id]?.max)
      assert.ok(calculate(next).dps >= calculate(initial).dps)
    }
  }
})
test('a servitor hits with its own stats, the buffs on it and nothing of its owner', () => {
  const owner = normalize({ ...initial, job: 96, weapon: 6608, armor: 58, spell: 1276 })
  const { a, crit, cycle, penalty } = calculate(owner)
  // Kai the Cat of 76: STR 40, DEX 30, no items.
  close(a.pAtk, 896 * 1.2 * 1.65)
  assert.equal(a.pAtkSpd, 278)
  assert.equal(a.critRate, 44)
  assert.equal(a.accCombat, 116)
  assert.equal(cycle, 1798)
  assert.equal(penalty, false)
  assert.ok(crit > 0)
  for (const change of [
    { weapon: 6579, enchant: 16 },
    { armor: 40 },
    { passives: false },
    { jewelry: [6658] },
  ])
    close(calculate(normalize({ ...owner, ...change })).dps, calculate(owner).dps)
  // Final Servitor is only for it, a stance of the owner only for him, a bow buff for neither.
  assert.equal(normalize({ ...owner, buffs: { 1349: 1 } }).buffs[1349], 1)
  assert.deepEqual(normalize({ ...owner, spell: 0, buffs: { 1349: 1 } }).buffs, {})
  // The Queen of the same summoner is never out together with Kai.
  const queen = calculate(withBuff(owner, 4699, 1)).dps
  close(queen, calculate(owner).dps)
  assert.ok(calculate(withBuff({ ...owner, job: 111, spell: 1278 }, 4699, 1)).dps > queen)
  // Below the first summon of this kind the best known one takes its place.
  assert.equal(normalize({ ...owner, level: 30 }).spell, 1111)
  assert.equal(normalize({ ...owner, level: 10 }).spell, 0)
})
