import test from 'node:test'
import assert from 'node:assert/strict'
import { chromium } from 'playwright'
import { pathToFileURL } from 'node:url'
import { calculate, db, initial, preset, withDebuff } from '../src/engine.ts'

async function openCalculator(t) {
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  t.after(() => browser.close())
  const page = await browser.newPage({ offline: true, viewport: { width: 1440, height: 940 } })
  page.setDefaultTimeout(3000)
  const errors = [],
    network = []
  page.on('pageerror', (e) => errors.push(e.message))
  page.on('request', (r) => {
    if (/^https?:/.test(r.url())) network.push(r.url())
  })
  await page.goto(pathToFileURL(process.env.DPS_FILE ?? 'dist/index.html').href)
  const button = (name) => page.getByRole('button', { name, exact: true })
  const pick = (name) => page.getByLabel(name, { exact: true })
  const dps = async () =>
    Number((await page.locator('output').innerText()).replace(/\s/g, '').replace(',', '.'))
  const near = async (b) => assert.ok(Math.abs((await dps()) - calculate(b).dps) < 0.051)
  t.after(() => {
    assert.deepEqual(errors, [])
    assert.deepEqual(network, [])
  })
  return { page, button, pick, dps, near }
}

test('standalone HTML works offline on desktop and phone', async (t) => {
  const { page, button, pick, dps, near } = await openCalculator(t)
  await near(initial)
  await button('Death Whisper').click()
  await near(preset(initial, [1242]))
  await button('Dance of Fire').click()
  await near(preset(initial, [1242, 274]))
  await button('Закріпити білд').click()
  await pick('Рівень Death Whisper').selectOption('1')
  await near({ ...initial, buffs: { 1242: 1, 274: 1 } })
  await button('Поміняти місцями').click()
  await near(preset(initial, [1242, 274]))
  await page.reload()
  await page.waitForFunction(
    () =>
      document.querySelector('button[aria-label="Death Whisper"]')?.getAttribute('aria-pressed') ===
      'true',
  )
  await near(preset(initial, [1242, 274]))
  await button('Відкріпити').click()
  await pick('Пошук бафа').fill('Chant of Rage')
  await button('Chant of Rage').click()
  assert.equal(await button('Зняти Death Whisper').count(), 0)
  await button('Зняти всі').click()
  await near(initial)
  await page.getByText('Автопідбір за DPS', { exact: true }).click()
  await button('Додати бафи').click()
  assert.equal(await page.locator('article button[aria-pressed=true]').count(), 5)
  assert.ok((await dps()) > 1000)
  await button('Зняти всі').click()
  await button('Набір бійця').click()
  assert.ok((await dps()) > 1000)
  await button('За DPS').click()
  await button('Зняти всі').click()
  await pick('Готовий персонаж').selectOption('Дагер')
  await button('Свої').click()
  await button('Focus Death').click()
  const behind = await dps()
  await page.getByText('У лоб', { exact: true }).click()
  assert.ok((await dps()) < behind)
  await pick('Готовий персонаж').selectOption('Маг вогню')
  assert.equal(await page.getByRole('combobox', { name: 'Атака', exact: true }).inputValue(), '1230')
  const fire = await dps()
  await button('Набір мага').click()
  assert.ok((await dps()) > fire)
  await pick('Готовий персонаж').selectOption('Лучник')
  await page.getByRole('button', { name: /Зброя та SA/ }).click()
  await pick('Знайти · Зброя та SA').fill('6590')
  await page
    .getByText(/Angel Slayer - Critical Damage/)
    .first()
    .click()
  await near({ ...initial, weapon: 6590 })
  await page.getByRole('button', { name: /Ціль ·/ }).click()
  await pick('Знайти · Ціль').fill('Gremlin')
  await pick('Знайти · Ціль').press('Enter')
  assert.ok((await dps()) > 1000)
  await button('Задати вручну').click()
  await pick('P.Def').fill('500')
  await pick('P.Def').press('Enter')
  assert.ok((await dps()) < 1000)
  await pick('Рівень').fill('60')
  await pick('Рівень').press('Enter')
  await page.getByText(/Штраф за ранг/).waitFor()
  await page.getByText('Біжутерія та тату').click()
  await page.getByText('Ring of Baium', { exact: true }).click()
  await pick('DEX').fill('4')
  await pick('DEX').press('Enter')
  await page.getByRole('combobox', { name: 'Професія', exact: true }).selectOption('113')
  await button('Свої').click()
  assert.equal(await button('Frenzy').isDisabled(), true)
  await page.getByRole('combobox', { name: 'Здоров’я персонажа', exact: true }).selectOption('30')
  assert.equal(await button('Frenzy').isDisabled(), false)
  await button('Frenzy').click()
  await button('Усі').click()
  for (const width of [1440, 1024, 840, 790, 768, 430, 390, 360, 320]) {
    await page.setViewportSize({ width, height: 850 })
    await page.evaluate(() => document.fonts.ready)
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)
    assert.ok(overflow <= 1, 'horizontal overflow at ' + width + ': ' + overflow)
  }
  await page.setViewportSize({ width: 390, height: 850 })
  await button('Death Whisper').click()
  const output = await page.locator('output').boundingBox()
  assert.ok(output.y >= 0 && output.y < 180, 'DPS remains visible while scrolling')
  await page.getByRole('button', { name: /Налаштування$/ }).click()
  await page.getByRole('combobox', { name: 'Професія', exact: true }).waitFor()
  await button('Сховати налаштування').click()
})

test('client icons, both debuff actors, slot limits, removal, swapping and restoring offline', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  const rack = page.getByRole('region', { name: 'Слоти ефектів' })
  async function counters(buffs, music, debuffs) {
    for (const [title, n, max] of [
      ['Бафи', buffs, 24],
      ['Пісні й танці', music, 12],
      ['Дебафи', debuffs, 4],
    ]) {
      const row = rack.getByRole('region', { name: title, exact: true })
      await row.getByText(n + '/' + max, { exact: true }).waitFor()
      assert.equal(await row.locator('img').count(), n)
      assert.equal(await row.locator('button[title]').count(), max)
    }
  }
  const side = (name) => page.getByRole('radio', { name, exact: true })
  await counters(0, 0, 0)
  for (const id of [1242, 274, 1077, 1040]) {
    const image = button(db.effects[id].name).locator('img')
    assert.equal(await image.getAttribute('src'), db.icons[id])
  }
  await button('Death Whisper').click()
  await button('Dance of Fire').click()
  await counters(1, 1, 0)
  assert.equal(await button('Зняти Death Whisper').locator('img').getAttribute('src'), db.icons[1242])
  await button('Дебафи · вільне місце 1').click()
  await button('Hex на цілі').click()
  const bothBuffs = preset(initial, [1242, 274])
  const hex = withDebuff(bothBuffs, 122, 15, 'target')
  await near(hex)
  await button('Закріпити білд').click()
  await side('На персонажі').click()
  await button('Power Break на персонажі').click()
  await pick('Рівень Power Break на персонажі').selectOption('1')
  const mixed = withDebuff(hex, 115, 1, 'player')
  await near(mixed)
  await button('Wind Shackle на персонажі').click()
  await side('На цілі').click()
  await button('Curse Gloom на цілі').click()
  await counters(1, 1, 4)
  assert.ok(await button('Armor Crush на цілі').isDisabled())
  await button('Mass Gloom на цілі').click()
  await counters(1, 1, 4)
  assert.equal(await button('Зняти Curse Gloom на цілі').count(), 0)
  const full = withDebuff(withDebuff(mixed, 1206, 19, 'player'), 1382, 5, 'target')
  await near(full)
  await page.reload()
  await counters(1, 1, 4)
  await near(full)
  await button('Поміняти місцями').click()
  await counters(1, 1, 1)
  await near(hex)
  await button('Поміняти місцями').click()
  await page.setViewportSize({ width: 390, height: 840 })
  await button('Зняти Mass Gloom на цілі').click({ button: 'right' })
  await button('Зняти Wind Shackle на персонажі').click()
  await counters(1, 1, 2)
  await near(mixed)
  await button('Зняти всі').click()
  await counters(0, 0, 0)
  await near(initial)
  // Load a filled preset and exercise replacement and independent slot release through the UI.
  const filled = preset(full, db.support)
  await page.evaluate(
    (build) => localStorage.setItem('aden-dps-1', JSON.stringify({ build, pin: null })),
    filled,
  )
  await page.reload()
  await counters(24, 12, 4)
  await near(filled)
  assert.ok(await button('Regeneration').isDisabled())
  assert.ok(await button('Song of Water').isDisabled())
  await button('Зняти Song of Earth').click()
  await counters(24, 11, 4)
  assert.ok(await button('Regeneration').isDisabled())
  await button('Song of Water').click()
  await button('Зняти Blessed Soul').click()
  await button('Regeneration').click()
  await counters(24, 12, 4)
  for (const width of [320, 390, 768, 775, 991, 992, 1024, 1220, 1440]) {
    await page.setViewportSize({ width, height: 850 })
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)
    assert.ok(overflow <= 1, 'overflow with all icons at ' + width + ' = ' + overflow)
    const layout = await rack
      .locator('img')
      .evaluateAll((imgs) =>
        imgs.every(
          (img) =>
            img.complete &&
            img.naturalWidth === 32 &&
            img.naturalHeight === 32 &&
            img.width > 18 &&
            img.width === img.height,
        ),
      )
    assert.ok(layout, 'square client icons at ' + width)
  }
  await page.evaluate(async () => {
    await Promise.all([...document.images].map((img) => img.decode()))
  })
})
