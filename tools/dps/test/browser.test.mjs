import test from 'node:test'
import assert from 'node:assert/strict'
import { chromium } from 'playwright'
import { pathToFileURL } from 'node:url'
import { execFileSync } from 'node:child_process'
import { readFile } from 'node:fs/promises'
import { calculate, db, initial, preset, withDebuff, supportPool, suggest } from '../src/engine.ts'
import { captureSet, forAI, readSets, setsKey } from '../src/sets.ts'

async function openCalculator(t, url = pathToFileURL(process.env.DPS_FILE ?? 'dist/index.html').href) {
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
  await page.goto(url)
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

async function readLibrary(page) {
  return readSets(await page.evaluate((key) => localStorage.getItem(key), setsKey))
}

async function chooseSupporters(page, names) {
  await page.getByRole('button', { name: 'Сапорти', exact: true }).click()
  const menu = page.getByRole('listbox', { name: 'Сапорти' })
  for (const name of names) await menu.getByRole('option', { name }).click()
  await page.keyboard.press('Escape')
}

async function currentBuild(page) {
  return page.evaluate(() => JSON.parse(localStorage.getItem('aden-dps-1')).build)
}

test('old build upgrades only when requested, keeps saved priorities and switches to a party cast in one slot', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  const old = preset(initial, [1242, 1363, 1077, 274, 269])
  const saved = { ...captureSet(old, [], []), required: 2, note: 'Мій порядок' }
  await page.evaluate(
    ({ key, saved }) => {
      localStorage.setItem(key, JSON.stringify([saved]))
      localStorage.setItem(
        'aden-dps-1',
        JSON.stringify({ build: saved.build, pin: saved.build, roster: [] }),
      )
    },
    { key: setsKey, saved },
  )
  await page.reload()
  await button('Оновити бафи').waitFor()
  await near(old)
  assert.deepEqual((await currentBuild(page)).buffOrder, old.buffOrder)
  await page
    .getByText(/Death Whisper → Improved Critical Attack 11.*Dance of Fire → Rhythm of Critical 7/)
    .waitFor()
  await button('Оновити бафи').click()
  await near(old)
  assert.deepEqual((await currentBuild(page)).buffOrder, [11004, 1363, 11033])
  assert.deepEqual(await readLibrary(page), [saved])
  assert.ok(await button('Focus').isDisabled())
  await button('Групові').click()
  await pick('Пошук бафа').fill('Death Whisper')
  const mass = button('Mass Improved Critical Attack')
  assert.equal(await mass.locator('img').getAttribute('src'), db.icons[31004])
  assert.match(await mass.innerText(), /На групу.*160 MP.*Focus \+ Death Whisper/)
  await mass.click()
  await near(old)
  assert.deepEqual((await currentBuild(page)).buffOrder, [31004, 1363, 11033])
  await page.reload()
  await button('Зняти Mass Improved Critical Attack').waitFor()
  await button('Поміняти місцями').click()
  await button('Зняти Death Whisper').waitFor()
  assert.deepEqual((await currentBuild(page)).buffOrder, old.buffOrder)
  await chooseSupporters(page, [/Warcryer/, /Bladedancer/])
  await button('Залишити доступні').click()
  assert.deepEqual((await currentBuild(page)).buffOrder, [11014, 1363, 11033])
  assert.deepEqual(await readLibrary(page), [saved])
  await near(old)
})

test('Lu4 party casts share the coin, leave music slots free and show the actual Stigma rank', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  await chooseSupporters(page, [/Warsmith/, /Bounty Hunter/, /Paladin/, /Bladedancer/, /Shillien Elder/])
  await button('Групові').click()
  const ids = [11155, 11071, 11061, 11107]
  for (const id of ids) {
    const choice = button(db.effects[id].name)
    assert.equal(await choice.locator('img').getAttribute('src'), db.icons[id])
    await choice.click()
  }
  await near(preset(initial, ids))
  const rack = page.getByRole('region', { name: 'Слоти ефектів' })
  await rack.getByText('1/24', { exact: true }).waitFor()
  await rack.getByText('0/12', { exact: true }).waitFor()
  const cycle = page.getByRole('region', { name: 'Середній DPS' })
  assert.match(await cycle.innerText(), /Монетка.*50%.*50%/)
  assert.match(await cycle.innerText(), /У середньому/)
  await button('Дебафи').click()
  const stigma = button('Stigma of Shilien на цілі')
  assert.match(await stigma.innerText(), /ШЕ · рів. 8/)
  await pick('Рівень сапорта Shillien Saint').selectOption('40')
  assert.match(await stigma.innerText(), /ШЕ · рів. 1/)
  await stigma.click()
  assert.deepEqual((await currentBuild(page)).debuffs, [{ id: 11235, rank: 1, side: 'target' }])
  await near(preset(initial, ids))
  for (const width of [320, 390, 768]) {
    await page.setViewportSize({ width, height: 840 })
    assert.ok(
      await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1),
      'overflow at ' + width,
    )
  }
})

test('Lu4 shield skills require the left hand shield and survive a reload only when equipped', async (t) => {
  const { page, button, pick } = await openCalculator(t)
  const shield = page.getByText('Щит у лівій руці', { exact: true })
  assert.equal(await shield.count(), 0)
  await page.getByRole('combobox', { name: 'Професія', exact: true }).selectOption('90')
  await page.getByRole('button', { name: /Зброя та SA/ }).click()
  await pick('Знайти · Зброя та SA').fill('9029')
  await pick('Знайти · Зброя та SA').press('Enter')
  await button('Свої').click()
  const deflect = button('Shield Deflect Magic')
  await deflect.click()
  assert.equal((await currentBuild(page)).buffs[11158], 1)
  await shield.click()
  assert.equal((await currentBuild(page)).buffs[11158], undefined)
  assert.ok(await deflect.isDisabled())
  await page.reload()
  await button('Свої').click()
  assert.ok(await deflect.isDisabled())
  await shield.click()
  assert.ok(await deflect.isEnabled())
})

test('Lu4 target controls keep Holy Strike and Final Verdict tied to the selected monster', async (t) => {
  const { page, button, pick, dps } = await openCalculator(t)
  const job = page.getByRole('combobox', { name: 'Професія', exact: true })
  const attack = page.getByRole('combobox', { name: 'Атака', exact: true })
  await job.selectOption('90')
  assert.ok(await attack.locator('option[value="49"]').isDisabled())
  await button('Задати вручну').click()
  const undead = page.getByText('Ціль належить до нежиті', { exact: true })
  await undead.click()
  await attack.selectOption('49')
  await undead.click()
  assert.equal(await attack.inputValue(), '0')
  await job.selectOption('98')
  await attack.selectOption('11296')
  const high = await dps()
  await page.getByText('HP цілі не більше 30%', { exact: true }).click()
  const low = await dps()
  assert.ok(low > high)
  await button('Дебафи').click()
  await button('Seal of Judgment на цілі').click()
  assert.ok((await dps()) > low)
  await page.reload()
  assert.equal((await currentBuild(page)).targetLowHp, true)
  assert.ok((await dps()) > low)
})

test('tank filter covers both ranks, aura replacements, Crusher sides, own skills and phone layout', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  const cycle = page.getByRole('region', { name: 'DPS з відкатом танка' })
  await button('Танки').click()
  await chooseSupporters(page, [/Paladin/, /Temple Knight/, /Dark Avenger/, /Shillien Knight/])
  assert.equal(await page.locator('article').count(), 9)
  for (const id of [11051, 11052, 11053, 11054, 11155, 11156, 11157, 11173, 341]) {
    const name = db.effects[id].name + (id === 11054 ? ' на цілі' : '')
    assert.equal(await button(name).locator('img').getAttribute('src'), db.icons[id])
  }
  const sk = pick('Рівень сапорта Shillien Knight')
  await pick('Рівень сапорта Shillien Templar').selectOption('67')
  assert.equal(await button('Spirit of Shillien').count(), 0)
  await sk.selectOption('68')
  await button('Spirit of Shillien').click()
  assert.match(await cycle.innerText(), /30 с кожні 300 с/)
  await near({ ...initial, buffs: { 11053: 1 } })
  await sk.selectOption('75')
  await pick('Рівень Spirit of Shillien').selectOption('2')
  assert.match(await cycle.innerText(), /30 с кожні 180 с/)
  assert.match(await cycle.innerText(), /У середньому 269,8 DPS/)
  await near(preset(initial, [11053]))
  for (const width of [320, 390, 768, 810, 1024, 1440]) {
    await page.setViewportSize({ width, height: 840 })
    assert.ok(
      await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1),
      'overflow at ' + width,
    )
  }
  await button('Touch of Eva').click()
  assert.deepEqual((await currentBuild(page)).buffOrder, [11052])
  await button('Flame Icon').click()
  assert.deepEqual((await currentBuild(page)).buffOrder, [11051])
  const crusher = button('Insane Crusher на цілі')
  assert.match(await crusher.innerText(), /60 MP.*Сила удару 4065/)
  await crusher.click()
  await pick('Рівень Insane Crusher на цілі').selectOption('1')
  assert.match(await crusher.innerText(), /60 MP.*Сила удару 2905/)
  await near(preset(initial, [11051]))
  await button('Дебафи').click()
  await page.getByRole('radio', { name: 'На персонажі' }).click()
  await button('Insane Crusher на персонажі').click()
  await page.reload()
  await button('Активні · 3').click()
  assert.equal(await sk.inputValue(), '75')
  assert.deepEqual(
    (await currentBuild(page)).debuffs.map((d) => d.side),
    ['target', 'player'],
  )
  await button('Зняти всі').click()
  await button('Усі сапорти').click()
  await page.getByRole('combobox', { name: 'Професія', exact: true }).selectOption('91')
  await button('Свої').click()
  assert.match(await button('Insane Crusher на цілі').innerText(), /Власне вміння · рів. 2/)
  await page.getByRole('combobox', { name: 'Професія', exact: true }).selectOption('90')
  await button('Свої').click()
  assert.match(await button('Flame Icon').innerText(), /Власне вміння · рів. 2/)
  assert.equal(await button('Insane Crusher на цілі').count(), 0)
})

test('save one click, edit order and mandatory buffs, share text, reload and reapply to the calculator', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  const dialog = page.getByRole('dialog')
  await button('Сапорти').click()
  const menu = page.getByRole('listbox', { name: 'Сапорти' })
  await menu.getByRole('option', { name: /Warcryer/ }).click()
  await menu.getByRole('option', { name: /Bishop/ }).click()
  await page.keyboard.press('Escape')
  await pick('Рівень сапорта Doom Cryer').selectOption('78')
  await button('Chant of Blood Awakening').click()
  await button('Chant of Critical Attack').click()
  await button('Chant of Victory').click()
  await button('Дебафи').click()
  await button('Hex на цілі').click()
  await button('Зберегти набір').click()
  assert.equal((await readLibrary(page)).length, 1)
  await pick('Назва набору').fill('Кріт на першому місці')
  await pick('Побажання для ШІ').fill('Для фарму вдвох. Потрібен вампіризм.')
  await button('Вище · Chant of Critical Attack').click()
  await page.getByRole('combobox', { name: 'Обов’язкові бафи' }).click()
  await page.getByRole('option', { name: /Обов’язкові · 2 / }).click()
  const grab = await button('Reorder Chant of Victory').boundingBox()
  const top = await button('Reorder Chant of Critical Attack').boundingBox()
  await page.mouse.move(grab.x + 8, grab.y + 8)
  await page.mouse.down()
  await page.mouse.move(top.x + 8, top.y - 3, { steps: 12 })
  await page.mouse.up()
  const sets = await readLibrary(page)
  assert.deepEqual(sets[0].build.buffOrder, [1363, 11014, 11013])
  assert.equal(sets[0].required, 2)
  const text = forAI(sets)
  assert.match(text, /1\. \[Обов’язково\] Chant of Victory/)
  assert.match(text, /Потрібен вампіризм/)
  assert.match(text, /На цілі · Hex/)
  // Intercept only writes to the isolated page's clipboard; do not touch the user's clipboard.
  await page.evaluate(() =>
    Object.defineProperty(navigator, 'clipboard', {
      value: {
        writeText: async (s) => {
          window.testCopy = s
        },
      },
    }),
  )
  await button('Копіювати для ШІ').click()
  await button('Скопійовано').waitFor()
  assert.equal(await page.evaluate(() => window.testCopy), text)
  const [download] = await Promise.all([
    page.waitForEvent('download'),
    button('Завантажити TXT').click(),
  ])
  assert.equal(download.suggestedFilename(), 'Aden - Кріт на першому місці.txt')
  assert.equal(await readFile(await download.path(), 'utf8'), text)
  await button('Перегляд').click()
  assert.equal(await dialog.getByRole('textbox').inputValue(), text)
  await button('Закрити набори').click()
  await button('Зняти всі').click()
  await button('Усі сапорти').click()
  await pick('Готовий персонаж').selectOption('Титан')
  await button('Закріпити білд').click()
  await page.reload()
  await button('Мої набори · 1').click()
  await dialog.getByRole('button', { name: /^Кріт на першому місці/ }).click()
  assert.equal(await pick('Назва набору').inputValue(), sets[0].name)
  await button('Відкрити в калькуляторі').click()
  await near(sets[0].build)
  assert.equal(await pick('Рівень сапорта Doom Cryer').inputValue(), '78')
  await button('Поміняти місцями').waitFor()
  assert.deepEqual(
    await page
      .getByRole('region', { name: 'Слоти ефектів' })
      .locator('button:has(img)')
      .evaluateAll((nodes) => nodes.map((el) => el.getAttribute('aria-label'))),
    [
      'Зняти Chant of Victory',
      'Зняти Chant of Critical Attack',
      'Зняти Chant of Blood Awakening',
      'Зняти Hex на цілі',
    ],
  )
})

test('rank saved examples, copy manually when denied, and confirm deletion on a narrow screen', async (t) => {
  const { page, button, pick } = await openCalculator(t)
  const dialog = page.getByRole('dialog')
  await page.setViewportSize({ width: 390, height: 820 })
  await button('Мої набори · 0').click()
  await button('Зберегти поточний набір').click()
  await pick('Назва набору').fill('Порожній')
  await button('Закрити набори').click()
  await button('Набір бійця').click()
  await button('Зберегти набір').click()
  await pick('Назва набору').fill('Мій пріоритет')
  for (const width of [320, 390, 768, 1440]) {
    await page.setViewportSize({ width, height: 820 })
    assert.ok(await dialog.evaluate((el) => el.scrollWidth <= el.clientWidth + 1))
  }
  await page.setViewportSize({ width: 390, height: 820 })
  await button('До всіх наборів').click()
  await button('Вище · Мій пріоритет').click()
  await page.reload()
  const sets = await readLibrary(page)
  assert.deepEqual(
    sets.map((item) => item.name),
    ['Мій пріоритет', 'Порожній'],
  )
  await button('Мої набори · 2').click()
  await page.evaluate(() => Object.defineProperty(navigator, 'clipboard', { value: undefined }))
  await button('Копіювати всі для ШІ').click()
  const area = dialog.getByRole('textbox', { name: 'Текст для ШІ' })
  assert.equal(await area.inputValue(), forAI(sets))
  await page.waitForFunction(() => {
    const field = document.querySelector('dialog textarea')
    return field && field.selectionStart === 0 && field.selectionEnd === field.value.length
  })
  await button('До редагування').click()
  const [download] = await Promise.all([page.waitForEvent('download'), button('Усі в TXT').click()])
  assert.equal(await readFile(await download.path(), 'utf8'), forAI(sets))
  await dialog.getByRole('button', { name: /^Порожній/ }).click()
  await button('Видалити набір').click()
  await button('Скасувати').click()
  assert.equal((await readLibrary(page)).length, 2)
  await button('Видалити набір').click()
  await button('Видалити').click()
  assert.deepEqual(await readLibrary(page), [sets[0]])
})

test('storage problems warn before closing without overwriting an unreadable library', async (t) => {
  const { page, button } = await openCalculator(t)
  await page.evaluate((key) => localStorage.setItem(key, 'invalid'), setsKey)
  await page.reload()
  await button('Зберегти набір').click()
  await page.getByText(/Зміни лишилися у вкладці/).waitFor()
  assert.equal(await page.evaluate((key) => localStorage.getItem(key), setsKey), 'invalid')
  await button('Перегляд').click()
  assert.match(await page.getByRole('dialog').getByRole('textbox').inputValue(), /Sagittarius 78/)
})

test('two tabs share new sets but a stale editor cannot overwrite another save', async (t) => {
  const { page, button, pick } = await openCalculator(t)
  const [other] = await Promise.all([
    page.waitForEvent('popup'),
    page.evaluate(() => {
      window.open(location.href, '_blank')
    }),
  ])
  const otherButton = (name) => other.getByRole('button', { name, exact: true })
  await otherButton('Мої набори · 0').waitFor()
  await button('Зберегти набір').click()
  await pick('Назва набору').fill('Основний набір')
  await otherButton('Мої набори · 1').click()
  await other.getByRole('button', { name: /^Основний набір/ }).waitFor()
  await otherButton('Закрити набори').click()
  await otherButton('Зберегти набір').click()
  const shared = await readLibrary(other)
  assert.equal(shared.length, 2)
  await pick('Назва набору').fill('Локальна зміна')
  await page.getByText(/Зміни лишилися у вкладці/).waitFor()
  assert.deepEqual(await readLibrary(page), shared)
  await button('Перегляд').click()
  assert.match(await page.getByRole('dialog').getByRole('textbox').inputValue(), /Локальна зміна/)
})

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
  await page.getByRole('button', { name: /Зброя та SA.*B · Demon's Dagger/ }).waitFor()
  assert.equal(
    await page.getByRole('combobox', { name: 'Комплект броні', exact: true }).inputValue(),
    '34',
  )
  assert.equal(await page.getByText(/Штраф за ранг/).count(), 0)
  await page.getByText('Біжутерія та тату').click()
  await page.getByText('Ring of Baium', { exact: true }).click()
  await page.getByText(/Штраф за ранг/).waitFor()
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
      ['Ритми, пісні й танці', music, 12],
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
  const filled = preset(
    full,
    db.support.filter((i) => !db.effects[i].pair && !db.effects[i].tank && !db.effects[i].massOf),
  )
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

test('Warcryer and Bishop filter, ranks, saved roster, presets and automatic buff picks', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  const cards = page.locator('article')
  const caster = (name) => page.getByRole('listbox', { name: 'Сапорти' }).getByRole('option', { name })
  await button('Сапорти').click()
  await caster(/Warcryer/).click()
  await page.getByPlaceholder('Назва професії').fill('біш')
  await caster(/Bishop/).click()
  await page.keyboard.press('Escape')
  await button('Доступні · 40').waitFor()
  assert.equal(await cards.count(), 40)
  assert.equal(await button('Haste').count(), 0)
  assert.equal(await button('Chant of Fury').count(), 0)
  assert.equal(await button('Chant of Blood Awakening').count(), 1)
  assert.equal(await button('Death Whisper').count(), 0)
  assert.equal(await button('Dance of Fire').count(), 0)
  assert.equal(await button('Hex на цілі').count(), 0)
  assert.equal(await button('Rapid Shot').count(), 0)
  assert.equal(await button('Focus').count(), 0)
  assert.match(await button('Improved Critical Attack').innerText(), /Бішоп · рів. 4/)
  assert.equal(await pick('Рівень Improved Combat').locator('option').count(), 5)
  await pick('Рівень сапорта Doom Cryer').selectOption('69')
  assert.equal(await button('Chant of Victory').count(), 0)
  await pick('Рівень сапорта Warcryer').selectOption('70')
  assert.match(await button('Chant of Victory').innerText(), /Сила кріта \+6%/)
  assert.equal(await button("Magnus' Chant").count(), 0)
  await pick('Рівень сапорта Warcryer').selectOption('78')
  assert.match(await button('Chant of Victory').innerText(), /Сила кріта \+10%/)
  assert.equal(await button("Magnus' Chant").count(), 1)
  await button('За DPS').click()
  await pick('Пошук бафа').fill('Chant of Rage')
  await button('Chant of Critical Attack').waitFor()
  assert.equal(await button('Chant of Rage').count(), 0)
  await button('Chant of Critical Attack').click()
  await near(preset(initial, [11014]))
  await page.reload()
  await button('Доступні · 40').waitFor()
  assert.equal(await pick('Рівень сапорта Doom Cryer').inputValue(), '78')
  await near(preset(initial, [11014]))
  await button('Зняти всі').click()
  await page.getByText('Автопідбір за DPS', { exact: true }).click()
  await button('Додати бафи').click()
  const pool = supportPool([
    { job: 116, level: 78 },
    { job: 97, level: 80 },
  ])
  await near(suggest(initial, 5, pool))
  assert.equal(await cards.count(), 5)
  await button('Набір бійця').click()
  const kit = await page.evaluate(() => JSON.parse(localStorage.getItem('aden-dps-1')).build)
  assert.equal(kit.buffs[11014], 11)
  assert.equal(kit.buffs[11350], 5)
  for (const [id, rank] of Object.entries(kit.buffs)) assert.equal(rank, pool[id].max)
  await button('Зняти всі').click()
  await button('Ритми, пісні й танці').click()
  assert.equal(await cards.count(), 0)
  await button('Сапорти').click()
  await caster(/Bladedancer/).click()
  await caster(/Sword Singer/).click()
  await page.keyboard.press('Escape')
  assert.equal(await cards.count(), 15)
  assert.equal(await button('Dance of Fire').count(), 0)
  assert.equal(await button('Song of Hunter').count(), 0)
  assert.match(await button('Rhythm of Critical').innerText(), /СвС · рів. 7.*БД · рів. 7/)
  await button('Rhythm of Critical').click()
  await button('Свої').click()
  await button('Rapid Shot').click()
  await button('Дебафи').click()
  await button('Hex на цілі').click()
  await near(withDebuff(preset(initial, [11033, 99]), 122, 15, 'target'))
  await button('Усі сапорти').click()
  await button('Death Whisper').waitFor()
})

test('roster changes leave active effects alone until applied and keep shared spells unique', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  const original = preset(initial, [11004, 274])
  await button('Improved Critical Attack').click()
  await button('Dance of Fire').click()
  await button('Закріпити білд').click()
  await page.setViewportSize({ width: 390, height: 850 })
  await button('Сапорти').click()
  const menu = page.getByRole('listbox', { name: 'Сапорти' })
  await menu.getByRole('option', { name: /Bishop/ }).click()
  await menu.getByRole('option', { name: /Prophet/ }).click()
  await page.keyboard.press('Escape')
  await near(original)
  assert.equal(await button('Improved Critical Attack').count(), 1)
  assert.equal(await pick('Рівень Improved Critical Attack').locator('option').count(), 11)
  await button('Прибрати Hierophant').click()
  await near(original)
  await page.getByText(/Improved Critical Attack 11 → 4/).waitFor()
  await button('Активні · 2').click()
  await button('Dance of Fire').waitFor()
  await button('Залишити доступні').click()
  await near({ ...initial, buffs: { 11004: 4 } })
  await button('Поміняти місцями').click()
  await near(original)
  await button('Доступні · 18').click()
  for (const width of [320, 390, 768, 792, 1024, 1440]) {
    await page.setViewportSize({ width, height: 850 })
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1))
  }
  await pick('Рівень сапорта Cardinal').selectOption('1')
  await button('Доступні · 0').waitFor()
  assert.equal(await page.locator('article').count(), 0)
  assert.equal(await button('Набір бійця').isDisabled(), true)
  await button('Показати всі').click()
  await button('Dance of Fire').waitFor()
  await near(original)
})

test('advisor previews without changing the build, compares buffers, explains, applies and preserves priorities', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  await page.evaluate(() =>
    Object.defineProperty(navigator, 'clipboard', {
      value: {
        writeText: async (text) => {
          window.copied = text
        },
      },
    }),
  )
  await button('Підібрати білд').click()
  const dialog = page.getByRole('dialog')
  const text = pick('Опиши ситуацію або встав відповідь ADEN1')
  await button('Порівняти сапортів').click()
  assert.match(await text.inputValue(), /BD, SVS/)
  await button('Запит для чату').click()
  assert.match(await page.evaluate(() => window.copied), /ADEN1 .*[\s\S]*BD, SVS/)
  await button('Підібрати').click()
  await button('Застосувати білд').waitFor()
  const content = await dialog.innerText()
  assert.match(content, /Перевірено складів · 9/)
  assert.match(content, /Doom Cryer 80/)
  assert.match(content, /Hierophant 80/)
  assert.match(content, /Dominator 80/)
  assert.match(content, /1\s771,3 DPS/)
  assert.deepEqual(await currentBuild(page), initial)
  await dialog.getByText('Prophecy of Earth · 2', { exact: true }).click()
  assert.match(await dialog.innerText(), /Сила кріта \+10%/)
  await dialog.getByText(/3\. .*Dominator 80/).click()
  assert.match(await dialog.innerText(), /1\s441,7 DPS у середньому/)
  await dialog.getByText(/2\. .*Doom Cryer 80/).click()
  await button('Копіювати план').click()
  assert.match(await page.evaluate(() => window.copied), /Chant of Victory 2 · Doom Cryer/)
  await button('Застосувати білд').click()
  await button('Зняти Chant of Victory').waitFor()
  const b = await currentBuild(page)
  assert.equal(b.buffOrder[0], 11033)
  await near(b)
  const saved = await page.evaluate(() => JSON.parse(localStorage.getItem('aden-dps-1')))
  assert.deepEqual(saved.pin, initial)
  assert.deepEqual(
    saved.roster.map((m) => m.job),
    [107, 100, 105, 116],
  )
  await button('Зберегти набір').click()
  await button('Закрити набори').waitFor()
  assert.deepEqual((await readLibrary(page))[0].build.buffOrder, b.buffOrder)
})

test('party advisor can manually add, configure, save, reopen and apply an individual without altering other sets', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  const dialog = page.getByRole('dialog')
  const party = () => dialog.getByText('Вся пачка', { exact: true }).click()
  await button('Підібрати білд').click()
  await party()
  await button('Додати персонажа').click()
  await page.getByRole('button', { name: /Професія учасника 2/ }).click()
  await page
    .getByRole('listbox')
    .getByRole('option', { name: /Prophet/ })
    .click()
  await page.getByRole('button', { name: /Рівень учасника 2/ }).click()
  await page
    .getByRole('listbox')
    .getByRole('option', { name: /Рів. 74$/ })
    .click()
  await button('Підібрати').click()
  await button('Зберегти пачку').waitFor()
  assert.match(await dialog.innerText(), /2\. Prophet 74/)
  await button('Змінити умови').click()
  await button('Змішана пачка').click()
  await button('Підібрати').click()
  await button('Зберегти пачку').waitFor()
  assert.match(await dialog.innerText(), /Спільні ефекти/)
  assert.match(await dialog.innerText(), /DPS бійців \(2\).*→.*\(\+/)
  assert.match(await dialog.innerText(), /Mass Improved Condition/)
  await button('Окремо').click()
  assert.match(await dialog.innerText(), /Greater Shield · 3/)
  await page.getByRole('combobox', { name: 'Учасник для перегляду' }).click()
  await page
    .getByRole('listbox')
    .getByRole('option', { name: /2\. Sagittarius 78/ })
    .click()
  assert.match(await dialog.innerText(), /Greater Might · 3/)
  await button('Весь білд').click()
  assert.match(await dialog.innerText(), /Rhythm of Critical/)
  await button('Зберегти пачку').click()
  await button('Пачку збережено').waitFor()
  const items = await readLibrary(page)
  assert.equal(items.length, 6)
  assert.deepEqual(
    items.map((item) => item.party.member.role),
    ['tank', 'damage', 'damage', 'support', 'healer', 'support'],
  )
  assert.deepEqual(await currentBuild(page), initial)
  await button('Відкрити · Sagittarius 78').click()
  await button('Зняти Greater Might').waitFor()
  await near(items[1].build)
  await button('Мої набори · 6').waitFor()
  await page.reload()
  await button('Підібрати білд').click()
  await party()
  await page.getByRole('combobox', { name: 'Відкрити пачку' }).click()
  await page
    .getByRole('listbox')
    .getByRole('option', { name: /Пачка 1/ })
    .click()
  assert.match(await dialog.innerText(), /З набору «Пачка 1/)
  await button('Підібрати').click()
  await button('Зберегти пачку').waitFor()
  await button('Відкрити · Phoenix Knight 78').click()
  await button('Зняти Greater Shield').waitFor()
  assert.equal((await currentBuild(page)).job, 90)
  await near(items[0].build)
  assert.deepEqual(await readLibrary(page), items)
})

test('party advisor can compare a healer and two buffers with the roster already on screen', async (t) => {
  const { page, button, pick } = await openCalculator(t)
  await button('Підібрати білд').click()
  const dialog = page.getByRole('dialog')
  await dialog.getByText('Вся пачка', { exact: true }).click()
  await button('Додати персонажа').click()
  await dialog
    .getByRole('button', { name: /Пріоритет ×1/ })
    .first()
    .click()
  await dialog.getByRole('combobox', { name: 'Пріоритет', exact: true }).click()
  await page.getByRole('listbox').getByRole('option', { name: '×2' }).click()
  await pick('Опиши ситуацію або встав відповідь ADEN1').fill('Хіл 76 і варк 77 чи ПП 78')
  await button('Підібрати').click()
  await button('Зберегти пачку').waitFor()
  const report = await dialog.innerText()
  assert.match(report, /Пачка · 4/)
  assert.match(report, /Перевірено складів · 6/)
  assert.match(report, /DPS бійців \(2\)/)
  await button('Зберегти пачку').click()
  await button('Пачку збережено').waitFor()
  const saved = await readLibrary(page)
  assert.equal(saved.length, 4)
  assert.equal(saved[0].party.member.weight, 2)
  assert.deepEqual(
    saved.slice(0, 2).map((i) => i.build.job),
    [92, 92],
  )
  assert.equal(saved.filter((s) => s.party.member.role === 'healer').length, 1)
  assert.deepEqual(await currentBuild(page), initial)
})

test('advisor previews CLI links offline, rejects commands, supports compact screens and clipboard fallback', async (t) => {
  const { page, button, pick } = await openCalculator(t)
  const url = pathToFileURL(process.env.DPS_FILE ?? 'dist/index.html')
  const code = 'ADEN1 {"members":[[90,78,"tank",2],[92,78],[98,78],[97,78],[107,78]],"mode":"fixed"}'
  url.hash = 'aden=' + encodeURIComponent(code)
  await page.goto(url.href)
  await button('Зберегти пачку').waitFor()
  const dialog = page.getByRole('dialog')
  assert.match(await dialog.innerText(), /Пачка · 5/)
  assert.ok(!page.url().includes('#aden'))
  assert.deepEqual(await currentBuild(page), initial)
  const fits = async () => {
    for (const width of [320, 390, 768, 1440]) {
      await page.setViewportSize({ width, height: 840 })
      const { x, y, width: w, height: h } = await dialog.boundingBox()
      assert.ok(x >= -1 && y >= -1 && x + w <= width + 1 && y + h <= 841, 'dialog at ' + width)
      assert.equal(await dialog.evaluate((d) => d.scrollWidth - d.clientWidth), 0)
    }
  }
  await fits()
  await button('Змінити умови').click()
  await fits()
  assert.equal(
    await dialog
      .getByRole('button', { name: /Рівень учасника 1/ })
      .getByText('Рів. 78', { exact: true })
      .evaluate((e) => e.scrollWidth <= e.clientWidth),
    true,
  )
  await pick('Опиши ситуацію або встав відповідь ADEN1').fill('ADEN1 {"command":"bad"}')
  await button('Підібрати').click()
  assert.match(await dialog.innerText(), /Невідома умова/)
  await page.evaluate(() => Object.defineProperty(navigator, 'clipboard', { value: undefined }))
  await pick('Опиши ситуацію або встав відповідь ADEN1').fill('Хочу 2 лучники і танка')
  await button('Запит для чату').click()
  assert.match(await pick('Скопіюй цей текст').inputValue(), /Хочу 2 лучники і танка/)
  await button('Закрити підбір').click()
  assert.deepEqual(await currentBuild(page), initial)
})

test('advisor can interrupt an open party search without applying its results', async (t) => {
  const { page, button, pick } = await openCalculator(t)
  await button('Підібрати білд').click()
  const query = pick('Опиши ситуацію або встав відповідь ADEN1')
  await query.fill('Пак, 2 лучники, танк, маг, дестр, добери до 4 сапортів')
  await button('Підібрати').click()
  await button('Зупинити підбір').click()
  await button('Підібрати').waitFor()
  assert.match(await query.inputValue(), /добери до 4 сапортів/)
  assert.deepEqual(await currentBuild(page), initial)
  assert.deepEqual(await readLibrary(page), [])
})

async function openChatPage(t, query) {
  const output = execFileSync(process.execPath, ['advise.mjs', '--json', '-'], {
    input: query,
    encoding: 'utf8',
  })
  const report = JSON.parse(output)
  const file = pathToFileURL(process.env.DPS_FILE ?? 'dist/index.html').href
  const app = await openCalculator(t, file + '#build=' + encodeURIComponent(report.code))
  const { page, button } = app
  await button('План із чату').waitFor()
  assert.equal(await page.getByRole('dialog').count(), 0)
  assert.equal(await page.evaluate(() => localStorage.getItem('aden-dps-1')), null)
  await app.near(report.variants[0].members[0].build)
  return { ...app, report }
}

test('advisor chat party opens with actual buffs, keeps draft edits per member and switches alternatives offline', async (t) => {
  const { page, button, dps, near, report } = await openChatPage(
    t,
    '$dps Пак, 2 лучники 78, танк 76, БД 77, добери до 2 сапортів, один хіл, максимум DPS',
  )
  const [best, alternative] = report.variants
  const hero = best.members[0].build
  const switcher = page.getByRole('combobox', { name: 'Персонаж із пачки' })
  const select = async (name) => {
    await switcher.click()
    await page.getByRole('listbox').getByRole('option', { name }).click()
  }
  const total = page.getByText(/Пачка з чату · 6 · 3\s937,1 DPS бійців/)
  await total.waitFor()
  await button('Зняти Prophecy of Earth').waitFor()
  await button('Зняти Greater Might').waitFor()
  assert.equal(report.compared, 27)
  assert.deepEqual(
    best.supports.map((m) => m.job),
    [105, 98],
  )
  for (const width of [320, 390, 768, 1440]) {
    await page.setViewportSize({ width, height: 855 })
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width)
    const box = await switcher.boundingBox()
    assert.ok(box.x >= 0 && box.x + box.width <= width)
  }
  const untouched = JSON.stringify({ build: initial, pin: initial, roster: [] })
  await page.evaluate((value) => localStorage.setItem('aden-dps-1', value), untouched)
  await button('Зняти Greater Might').click()
  const edited = await dps()
  assert.ok(edited < best.members[0].activeDps)
  assert.equal(await total.count(), 0)
  await select(/3\. Phoenix Knight 76/)
  await near(best.members[2].build)
  assert.match(await page.title(), /Пачка · 6 · Phoenix Knight 76 — Aden DPS/)
  await select(/2\. Sagittarius 78/)
  await near(best.members[1].build)
  await select(/1\. Sagittarius 78/)
  assert.equal(await dps(), edited)
  assert.deepEqual(await readLibrary(page), [])
  await page.reload()
  await total.waitFor()
  await near(hero)
  await button('План із чату').click()
  const dialog = page.getByRole('dialog')
  await button('Зберегти пачку').waitFor()
  assert.match(await dialog.innerText(), /Перевірено складів · 27/)
  await button('Зберегти пачку').click()
  await button('Пачку збережено').waitFor()
  const items = await readLibrary(page)
  assert.equal(items.length, 6)
  assert.ok(items.every((item) => item.party.goal === 'dps'))
  assert.deepEqual(items[0].build, hero)
  await dialog.getByText(/2\. Додати · Eva's Saint 80, Doom Cryer 80/).click()
  await button('Відкрити · Sagittarius 78').click()
  await page.getByText(/Додано Eva's Saint 80, Doom Cryer 80/).waitFor()
  await near(alternative.members[0].build)
  await select(/6\. Doom Cryer 80/)
  await near(alternative.members[5].build)
  assert.equal(await page.evaluate(() => localStorage.getItem('aden-dps-1')), untouched)
})

test('a new link in the same tab replaces the build and a damaged one keeps saved data', async (t) => {
  const { page, button } = await openChatPage(t, 'Лучник 78, варк 78')
  await page.evaluate(
    () => (location.hash = '#build=' + encodeURIComponent('ADEN1 {"job":90,"team":[98]}')),
  )
  await page.getByText(/Білд із чату · Phoenix Knight/).waitFor()
  await page.evaluate(() => (location.hash = '#build=%'))
  await page.getByText(/Не вдалося прочитати білд із чату/).waitFor()
  assert.equal(await button('План із чату').count(), 0)
  assert.equal(await page.evaluate(() => localStorage.getItem('aden-dps-1')), null)
})

test('advisor solo links restore the recommended hero after edits and can save independent copies', async (t) => {
  const { page, button, near, report } = await openChatPage(
    t,
    '/dps Лучник 78, ПП 80, бішоп 80, СвС і БД',
  )
  const hero = report.variants[0].members[0].build
  await page.getByText(/Білд із чату · Sagittarius 78/).waitFor()
  assert.equal(await page.title(), 'Sagittarius 78 — Aden DPS')
  assert.equal(await page.getByRole('combobox', { name: 'Персонаж із пачки' }).count(), 0)
  await button('Зняти всі').click()
  await button('План із чату').click()
  await button('Застосувати білд').click()
  await near(hero)
  await button('Зберегти набір').click()
  await page.getByRole('dialog').waitFor()
  assert.deepEqual((await readLibrary(page))[0].build, hero)
  assert.equal(await page.evaluate(() => localStorage.getItem('aden-dps-1')), null)
})

test('party advisor can switch the same search between role balance and raw fighter damage', async (t) => {
  const { page, button } = await openCalculator(t)
  const dialog = page.getByRole('dialog')
  await button('Підібрати білд').click()
  await dialog.getByText('Вся пачка', { exact: true }).click()
  await button('Добрати сапортів').click()
  const chooseGoal = async (name) => {
    await dialog.getByRole('combobox', { name: 'Мета пачки' }).click()
    await page.getByRole('listbox').getByRole('option', { name }).click()
    await button('Підібрати').click()
    await button('Зберегти пачку').waitFor({ timeout: 12000 })
    assert.match(await dialog.innerText(), /Перевірено складів · 27/)
  }
  await chooseGoal('Максимум DPS')
  assert.match(
    await dialog.innerText(),
    /1\. Додати · Eva's Saint 80, Hierophant 80\s+3\s937,1 DPS бійців/,
  )
  await button('Змінити умови').click()
  await chooseGoal('Баланс ролей')
  assert.match(await dialog.innerText(), /1\. Додати · Eva's Saint 80, Hierophant 80/)
  assert.match(await dialog.innerText(), /Танк №3 .*зняти Dance of Berserker 3/)
  assert.deepEqual(await currentBuild(page), initial)
})

async function chooseLevelTarget(page, name, area = page) {
  await area.getByRole('combobox', { name: 'Кому змінити рівень' }).click()
  await page.getByRole('listbox').getByRole('option', { name }).click()
}
async function jumpLevel(page, level, area = page) {
  await area.getByRole('button', { name: /Встановити рівень/ }).click()
  await page
    .getByPlaceholder('Рівень', { exact: true })
    .and(page.locator('[aria-expanded=true]'))
    .fill(String(level))
  await page
    .getByRole('listbox')
    .getByRole('option', { name: 'Рів. ' + level, exact: true })
    .click()
}

test('the plain calculator shows the stepper above DPS and opens the whole-party form directly', async (t) => {
  const { page, button, near } = await openCalculator(t)
  const down = button('Знизити рівень на 1')
  await down.waitFor()
  assert.ok((await down.boundingBox()).y < (await page.locator('output').boundingBox()).y)
  assert.equal(await down.innerText(), '−1')
  assert.equal(await button('Підвищити рівень на 1').innerText(), '+1')
  const job = page.getByRole('combobox', { name: 'Професія', exact: true })
  for (const [level, upper, lower] of [
    [76, 92, 9],
    [40, 9, 7],
    [20, 7, 0],
  ]) {
    await jumpLevel(page, level)
    assert.equal(await job.inputValue(), String(upper))
    await down.click()
    assert.equal(await job.inputValue(), String(lower))
    assert.equal((await currentBuild(page)).job, 92)
    await button('Підвищити рівень на 1').click()
    assert.equal(await job.inputValue(), String(upper))
  }
  await button('Повернути початковий білд').click()
  await near(initial)
  await button('Зібрати пачку').click()
  await button('Додати персонажа').click()
  await page
    .getByRole('dialog')
    .getByRole('button', { name: /Професія учасника 2/ })
    .waitFor()
  await button('Закрити підбір').click()
  await button('Зібрати пачку').click()
  await button('Додати персонажа').waitFor()
})

test('standalone magic and equipment return after changing class, and a saved filter still allows link entry', async (t) => {
  const { page, button, pick } = await openCalculator(t)
  await pick('Готовий персонаж').selectOption('Маг вогню')
  const wizard = await currentBuild(page)
  assert.equal(wizard.spell, 1230)
  await jumpLevel(page, 19)
  assert.equal((await currentBuild(page)).spell, 0)
  assert.equal(await page.getByRole('combobox', { name: 'Професія', exact: true }).inputValue(), '10')
  await button('Повернути початковий білд').click()
  assert.deepEqual(await currentBuild(page), wizard)
  await chooseSupporters(page, [/Warcryer/])
  await page.reload()
  await button('Вставити посилання').click()
  await pick('Посилання на білд').fill('ADEN1 {"members":[[92,40],[97,40]]}')
  await button('Відкрити білд').click()
  await page.getByText(/Пачка з чату · 2/).waitFor()
  assert.deepEqual(await currentBuild(page), wizard)
})

test('pasting a nine-member build recovers a missing link and levels all four archers and five supports', async (t) => {
  const { page, button, pick, dps } = await openCalculator(t)
  const code =
    'ADEN1 ' +
    JSON.stringify({
      keep: false,
      goal: 'dps',
      members: [92, 92, 102, 109, 97, 107].map((job, i) => ({ job, level: i < 4 ? 78 : 80 })),
      mode: 'search',
      candidates: [98, 115, 116, 96, 104, 111, 105, 112].map((job) => [job, 80]),
      limit: 3,
    })
  const link = 'http://127.0.0.1:8798/#build=' + encodeURIComponent(code)
  await button('Вставити посилання').click()
  const field = pick('Посилання на білд')
  await field.fill('http://127.0.0.1:8798/#build=%')
  await button('Відкрити білд').click()
  await page.getByText(/Посилання неповне/).waitFor()
  assert.deepEqual(await currentBuild(page), initial)
  await field.fill(link)
  await field.press('Enter')
  await page.getByText(/Пачка з чату · 9 · 8\s408,6 DPS бійців/).waitFor({ timeout: 12000 })
  await page.getByText('Усього дій 65 · На всіх 30 · Окремо 35 · Зняття 0').waitFor()
  assert.equal(await dps(), 2383.4)
  assert.ok(page.url().startsWith('file:'))
  const savedCode = decodeURIComponent(new URL(page.url()).hash.slice('#build='.length))
  assert.match(savedCode, /^ADEN1 /)
  assert.deepEqual(JSON.parse(savedCode.slice(6)), JSON.parse(code.slice(6)))
  const down = button('Знизити рівень на 1')
  const up = button('Підвищити рівень на 1')
  const job = page.getByRole('combobox', { name: 'Професія', exact: true })
  const names = async (expected, level) => {
    await page.getByRole('combobox', { name: 'Персонаж із пачки' }).click()
    const rows = await page.getByRole('listbox').getByRole('option').allInnerTexts()
    assert.deepEqual(
      rows.map((row) => row.split(' · ')[0]),
      expected.map((name, i) => i + 1 + '. ' + name + ' ' + (Array.isArray(level) ? level[i] : level)),
    )
    await page.keyboard.press('Escape')
  }
  const high = [
    'Sagittarius',
    'Sagittarius',
    'Moonlight Sentinel',
    'Ghost Sentinel',
    'Cardinal',
    'Spectral Dancer',
    'Hierophant',
    'Arcana Lord',
    "Eva's Saint",
  ]
  const second = [
    'Hawkeye',
    'Hawkeye',
    'Silver Ranger',
    'Phantom Ranger',
    'Bishop',
    'Bladedancer',
    'Prophet',
    'Warlock',
    'Elven Elder',
  ]
  await page
    .getByRole('combobox', { name: 'Кому змінити рівень' })
    .getByText('Усі разом', { exact: true })
    .waitFor()
  await page
    .getByRole('button', { name: /Встановити рівень/ })
    .getByText('78–80', { exact: true })
    .waitFor()
  const position = await down.boundingBox()
  await down.click()
  await names(high, [77, 77, 77, 77, 79, 79, 79, 79, 79])
  await jumpLevel(page, 76)
  await names(high, 76)
  await down.click()
  await names(second, 75)
  await jumpLevel(page, 40)
  await names(second, 40)
  await button('Зняти Dance of Fire').waitFor()
  assert.deepEqual(await down.boundingBox(), position)
  assert.equal(await job.inputValue(), '9')
  await down.click()
  await names(
    [
      'Rogue',
      'Rogue',
      'Elven Scout',
      'Assassin',
      'Cleric',
      'Palus Knight',
      'Cleric',
      'Human Wizard',
      'Elven Oracle',
    ],
    39,
  )
  await page.getByText(/Hawkeye → Rogue.*Bishop → Cleric.*Prophet → Cleric/).waitFor()
  assert.equal(await job.inputValue(), '7')
  assert.equal(await dps(), 17.8)
  assert.deepEqual(await down.boundingBox(), position)
  assert.equal(await button('Зняти Dance of Fire').count(), 0)
  await up.click()
  await names(second, 40)
  await button('Зняти Dance of Fire').waitFor()
  await jumpLevel(page, 20)
  await down.click()
  await names(
    [
      'Human Fighter',
      'Human Fighter',
      'Elven Fighter',
      'Dark Fighter',
      'Human Mystic',
      'Dark Fighter',
      'Human Mystic',
      'Human Mystic',
      'Elven Mystic',
    ],
    19,
  )
  assert.equal(await job.inputValue(), '0')
  await button('Повернути початковий білд').click()
  await names(high, [78, 78, 78, 78, 80, 80, 80, 80, 80])
  assert.equal(await dps(), 2383.4)
  assert.deepEqual(await currentBuild(page), initial)
})

test('only the tank drops group Berserker, while the entire party keeps identical music at each level', async (t) => {
  const { page, button, report, near } = await openChatPage(
    t,
    'Конста, танк 78, 2 лучники 78, БД 78, ПП 78, максимум DPS',
  )
  const best = report.variants[0]
  assert.equal(best.actions.removals, 2)
  assert.deepEqual(best.shared.find((c) => c.id === 11107).removeFrom, [1])
  assert.equal(await button('Зняти Dance of Berserker').count(), 0)
  assert.deepEqual(best.shared.find((c) => c.id === 21062).removeFrom, [1])
  assert.equal(await button('Зняти Mass Berserker Spirit').count(), 0)
  await page.getByText(/Танк №1 .*зняти Mass Berserker Spirit 5.*−8% P.Def та −16% M.Def/).waitFor()
  const music = best.shared.filter((p) => db.effects[p.id].category === 'music')
  assert.ok(music.length > 0)
  for (const p of music) await button('Зняти ' + db.effects[p.id].name).waitFor()
  await page.getByRole('combobox', { name: 'Персонаж із пачки' }).click()
  await page
    .getByRole('listbox')
    .getByRole('option', { name: /2\. Sagittarius 78/ })
    .click()
  await near(best.members[1].build)
  await button('Зняти Mass Berserker Spirit').waitFor()
  for (const p of music) await button('Зняти ' + db.effects[p.id].name).waitFor()
  await button('План із чату').click()
  const dialog = page.getByRole('dialog')
  assert.match(await dialog.innerText(), /Танк №1 .*зняти Mass Berserker Spirit 5/)
  await button('Зберегти пачку').click()
  await button('Пачку збережено').waitFor()
  const items = await readLibrary(page)
  assert.deepEqual(items[0].party.remove, [
    { id: 21062, rank: 5 },
    { id: 11107, rank: 3 },
  ])
  assert.ok(
    items
      .slice(1)
      .every((s) => s.build.buffs[21062] === 5 && s.build.buffs[11107] === 3 && !s.party.remove),
  )
  await button('Закрити підбір').click()
  await jumpLevel(page, 51)
  await page.getByText(/Танк №1 .*зняти Mass Berserker Spirit 4.*−7,25% P.Def та −14,5% M.Def/).waitFor()
  await jumpLevel(page, 34)
  await page.getByText(/Танк №1 .*зняти Mass Berserker Spirit 1.*−5% P.Def та −10% M.Def/).waitFor()
  await jumpLevel(page, 29)
  assert.equal(await button('Зняти Mass Berserker Spirit').count(), 0)
  assert.equal(await page.getByText(/Танк №1 .*зняти/).count(), 0)
  await button('Повернути початковий білд').click()
  await page.getByText(/Танк №1 .*зняти Mass Berserker Spirit 5/).waitFor()
  assert.deepEqual(await readLibrary(page), items)
})

test('quick levels on a chat duo show changes for either actor, both, direct fields, and reset', async (t) => {
  const { page, button, pick, dps, near, report } = await openChatPage(t, 'Лучник 78, варк 78')
  const original = report.variants[0].members[0].build
  const down = button('Знизити рівень на 1'),
    up = button('Підвищити рівень на 1')
  const restore = button('Повернути початковий білд')
  const pair = async (hero, caster) => {
    assert.equal(await pick('Рівень').inputValue(), String(hero))
    assert.equal(
      await pick(
        'Рівень сапорта ' + (caster >= 76 ? 'Doom Cryer' : caster >= 40 ? 'Warcryer' : 'Orc Mystic'),
      ).inputValue(),
      String(caster),
    )
    assert.equal(await button('Зняти Chant of Victory').count(), Number(caster >= 70))
  }
  await pair(78, 78)
  assert.ok(await restore.isDisabled())
  await down.click()
  await pair(77, 77)
  assert.equal(await dps(), 649.3)
  assert.match(await button('Зняти Chant of Victory').getAttribute('title'), /рів\. 2/)
  await up.click()
  await near(original)
  await chooseLevelTarget(page, /Doom Cryer 78/)
  await down.click()
  await pair(78, 77)
  assert.equal(await dps(), 767.5)
  for (const width of [320, 375, 390, 768, 998, 1440]) {
    await page.setViewportSize({ width, height: 860 })
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth), width)
    const level = page.getByRole('button', { name: /Встановити рівень/ })
    assert.ok(
      await level
        .getByText('Рів. 77', { exact: true })
        .evaluate((el) => el.scrollWidth <= el.clientWidth),
    )
  }
  await jumpLevel(page, 74)
  await pair(78, 74)
  assert.match(await button('Зняти Chant of Victory').getAttribute('title'), /рів\. 1/)
  await jumpLevel(page, 69)
  await pair(78, 69)
  await page.getByRole('button', { name: /Зміни бафів ·/ }).click()
  await page.getByText(/− Chant of Victory/).waitFor()
  await jumpLevel(page, 60)
  await pair(78, 60)
  if (await page.getByRole('button', { name: /Зміни бафів ·/ }).count())
    await page.getByRole('button', { name: /Зміни бафів ·/ }).click()
  await page.getByText(/Chant of Critical Attack 10 → 9/).waitFor()
  await jumpLevel(page, 1)
  await pair(78, 1)
  assert.ok(await down.isDisabled())
  await button('Доступні · 0').waitFor()
  await jumpLevel(page, 80)
  assert.ok(await up.isDisabled())
  await chooseLevelTarget(page, /Sagittarius 78/)
  await down.click()
  await pair(77, 80)
  await restore.click()
  await pair(78, 78)
  await near(original)
  await pick('Рівень сапорта Doom Cryer').selectOption('77')
  await pair(78, 77)
  await pick('Рівень').fill('75')
  await pick('Рівень').press('Enter')
  await pair(75, 77)
  const gear = pick('Спорядження за рівнем')
  assert.equal(await gear.isChecked(), true)
  assert.equal(
    await page.getByRole('combobox', { name: 'Комплект броні', exact: true }).inputValue(),
    '49',
  )
  await page.getByRole('button', { name: /Зброя та SA.*A · Shyeed's Bow - Focus/ }).waitFor()
  const adjusted = await dps()
  assert.equal(await page.getByText(/Діє штраф за ранг/).count(), 0)
  await page.getByText('Спорядження за рівнем', { exact: true }).click()
  assert.equal(await gear.isChecked(), false)
  assert.equal(
    await page.getByRole('combobox', { name: 'Комплект броні', exact: true }).inputValue(),
    '57',
  )
  await page.getByText('Діє штраф за ранг спорядження', { exact: true }).waitFor()
  assert.ok((await dps()) < adjusted)
  await down.click()
  await pair(74, 77)
  assert.equal(await gear.isChecked(), false)
  await up.click()
  await page.getByText('Спорядження за рівнем', { exact: true }).click()
  assert.equal(await dps(), adjusted)
  assert.equal(
    await page.getByRole('combobox', { name: 'Комплект броні', exact: true }).inputValue(),
    '49',
  )
  await restore.click()
  await near(original)
  await button('План із чату').waitFor()
  assert.equal(await page.evaluate(() => localStorage.getItem('aden-dps-1')), null)
  assert.deepEqual(await readLibrary(page), [])
})

test('quick levels in advisor preview keep the chosen runner-up and copy or apply the displayed levels only', async (t) => {
  const { page, button, pick } = await openCalculator(t)
  await page.evaluate(() =>
    Object.defineProperty(navigator, 'clipboard', {
      value: {
        writeText: async (s) => {
          window.clip = s
        },
      },
    }),
  )
  const dialog = page.getByRole('dialog')
  const inner = (name) => dialog.getByRole('button', { name, exact: true })
  await button('Підібрати білд').click()
  await pick('Опиши ситуацію або встав відповідь ADEN1').fill('Лучник 78, варк 78 чи ПП 78')
  await button('Підібрати').click()
  await button('Застосувати білд').waitFor()
  await dialog.getByText(/2\. Doom Cryer 78/).click()
  await chooseLevelTarget(page, /Doom Cryer 78/, dialog)
  await inner('Знизити рівень на 1').click()
  assert.match(await dialog.innerText(), /Doom Cryer 77/)
  assert.doesNotMatch(await dialog.innerText(), /Hierophant 78/)
  assert.deepEqual(await currentBuild(page), initial)
  await button('Код умов').click()
  const code = JSON.parse((await page.evaluate(() => window.clip)).replace(/^ADEN1 /, ''))
  assert.equal(code.level, 78)
  assert.deepEqual(code.team, [[116, 77]])
  assert.equal(code.mode, 'fixed')
  await button('Копіювати план').click()
  const text = await page.evaluate(() => window.clip)
  assert.match(text, /Doom Cryer 77/)
  assert.match(text, /Chant of Victory 2/)
  await inner('Повернути початковий білд').click()
  assert.match(await dialog.innerText(), /Перевірено складів · 2/)
  await inner('Знизити рівень на 1').click()
  await button('Застосувати білд').click()
  await button('План бафів').waitFor()
  assert.equal(await pick('Рівень сапорта Doom Cryer').inputValue(), '77')
  assert.equal((await currentBuild(page)).level, 78)
  assert.equal((await currentBuild(page)).buffs[1363], 2)
  await chooseLevelTarget(page, /Doom Cryer 77/)
  await button('Підвищити рівень на 1').click()
  await button('Зняти Chant of Victory').waitFor()
  assert.equal((await currentBuild(page)).level, 78)
  await page.reload()
  await button('Зняти Chant of Victory').waitFor()
  assert.equal(await pick('Рівень сапорта Doom Cryer').inputValue(), '78')
})

test('quick levels target several archers without moving their buffers and save the recalculated party', async (t) => {
  const { page, button, pick } = await openChatPage(
    t,
    'Пак, 2 лучники 78, ФР 78, варк 78, БД 77, максимум DPS',
  )
  await chooseLevelTarget(page, /Усі лучники/)
  await button('Знизити рівень на 1').click()
  assert.equal(await pick('Рівень').inputValue(), '77')
  assert.equal(await pick('Рівень сапорта Doom Cryer').inputValue(), '78')
  await chooseLevelTarget(page, /Усі сапорти/)
  await button('Знизити рівень на 1').click()
  assert.equal(await pick('Рівень').inputValue(), '77')
  assert.equal(await pick('Рівень сапорта Doom Cryer').inputValue(), '77')
  assert.equal(await pick('Рівень сапорта Spectral Dancer').inputValue(), '76')
  await button('Підвищити рівень на 1').click()
  await chooseLevelTarget(page, /2\. Sagittarius 77/)
  await button('Знизити рівень на 1').click()
  await page.getByRole('combobox', { name: 'Персонаж із пачки' }).click()
  await page
    .getByRole('listbox')
    .getByRole('option', { name: /2\. Sagittarius 76/ })
    .click()
  assert.equal(await pick('Рівень').inputValue(), '76')
  await button('Зняти Chant of Victory').waitFor()
  await pick('Рівень сапорта Doom Cryer').selectOption('69')
  assert.equal(await button('Зняти Chant of Victory').count(), 0)
  await button('План бафів').click()
  await button('Зберегти пачку').click()
  await button('Пачку збережено').waitFor()
  const items = await readLibrary(page)
  assert.deepEqual(
    items.map((item) => [item.build.job, item.build.level]),
    [
      [92, 77],
      [92, 76],
      [109, 77],
      [116, 69],
      [107, 77],
    ],
  )
  assert.ok(items.every((i) => i.party.goal === 'dps' && !i.build.buffs[1363]))
  await button('Закрити підбір').click()
  await button('Повернути початковий білд').click()
  await button('Зняти Chant of Victory').waitFor()
  assert.deepEqual(await readLibrary(page), items)
})

test('quick levels start directly from a manually selected buffer without replacing the saved baseline', async (t) => {
  const { page, button, pick } = await openCalculator(t)
  assert.equal(await button('Знизити рівень на 1').count(), 1)
  await chooseSupporters(page, [/Warcryer/])
  await button('Закріпити білд').click()
  await jumpLevel(page, 78)
  await button('Зняти Chant of Victory').waitFor()
  await button('Знизити рівень на 1').click()
  assert.equal(await pick('Рівень').inputValue(), '77')
  assert.equal(await pick('Рівень сапорта Doom Cryer').inputValue(), '77')
  const read = () => page.evaluate(() => JSON.parse(localStorage.getItem('aden-dps-1')))
  assert.deepEqual((await read()).pin, initial)
  await button('Повернути початковий білд').click()
  assert.deepEqual(await read(), { build: initial, pin: initial, roster: [{ job: 116, level: 80 }] })
})

test('equipment grade follows direct level entry and restores a custom bow, enchant and epic jewelry', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  const level = async (n) => {
    await pick('Рівень').fill(String(n))
    await pick('Рівень').press('Enter')
    const build = await currentBuild(page)
    assert.equal(build.level, n)
    assert.equal(calculate(build).penalty, false)
    await near(build)
    return build
  }
  await page.getByRole('button', { name: /Зброя та SA/ }).click()
  await pick('Знайти · Зброя та SA').fill('6595')
  await pick('Знайти · Зброя та SA').press('Enter')
  await pick('Заточка').fill('8')
  await pick('Заточка').press('Enter')
  await page.getByText('Біжутерія та тату').click()
  for (const name of ['Ring of Baium', 'Ring of Queen Ant', 'Necklace of Frintezza']) {
    await page.getByText(name, { exact: true }).click()
  }
  const before = await currentBuild(page)
  assert.equal(before.weapon, 6595)
  assert.equal(before.enchant, 8)
  assert.deepEqual(before.jewelry, [6658, 6660, 8191])
  await button('Закріпити білд').click()
  assert.deepEqual((await level(75)).jewelry, [6660, 8191])
  assert.deepEqual((await level(60)).jewelry, [6660])
  assert.deepEqual((await level(51)).jewelry, [])
  assert.equal((await level(19)).enchant, 0)
  assert.equal((await level(20)).enchant, 8)
  assert.deepEqual((await level(75)).jewelry, [6660, 8191])
  assert.deepEqual(await level(76), { ...before, level: 76 })
  assert.deepEqual(await level(78), before)
  const pin = await page.evaluate(() => JSON.parse(localStorage.getItem('aden-dps-1')).pin)
  assert.deepEqual(pin, before)
})

test('equipment grade in the advisor and main results is the one saved and used for DPS', async (t) => {
  const { page, button, pick, near } = await openCalculator(t)
  const dialog = page.getByRole('dialog')
  await button('Підібрати білд').click()
  await pick('Опиши ситуацію або встав відповідь ADEN1').fill('Лучник 78, варк 78')
  await button('Підібрати').click()
  await button('Застосувати білд').waitFor()
  await jumpLevel(page, 60, dialog)
  assert.match(await dialog.innerText(), /Bow of Peril/)
  assert.match(await dialog.innerText(), /Blue Wolf Leather Armor/)
  assert.deepEqual(await currentBuild(page), initial)
  await button('Застосувати білд').click()
  const before = await currentBuild(page)
  assert.equal(before.weapon, 287)
  assert.equal(before.armor, 34)
  assert.equal(before.level, 60)
  await near(before)
  await button('Зберегти набір').click()
  await button('Закрити набори').waitFor()
  const items = await readLibrary(page)
  assert.deepEqual(items.at(-1).build, before)
  await button('Закрити набори').click()
  await jumpLevel(page, 78)
  assert.equal((await currentBuild(page)).weapon, 7577)
  assert.equal((await currentBuild(page)).armor, 57)
  assert.deepEqual(await readLibrary(page), items)
})

test('equipment grade keeps separate gear for two archers through edits and party navigation', async (t) => {
  const { page, button, pick } = await openChatPage(t, 'Пак, 2 лучники 78, варк 78, БД 78')
  const select = async (name) => {
    await page.getByRole('combobox', { name: 'Персонаж із пачки' }).click()
    await page.getByRole('listbox').getByRole('option', { name }).click()
  }
  const jewelry = page.getByText('Біжутерія та тату', { exact: false }).first()
  await jewelry.click()
  await page.getByText('Ring of Baium', { exact: true }).click()
  await pick('Заточка').fill('10')
  await pick('Заточка').press('Enter')
  await chooseLevelTarget(page, /Усі лучники/)
  await jumpLevel(page, 60)
  assert.equal(await pick('Ring of Baium').isChecked(), false)
  assert.equal(await pick('Заточка').inputValue(), '10')
  await page.getByText(/Знято Ring of Baium/).waitFor()
  await page.getByText('Soulshot · заряд душі', { exact: true }).click()
  await select(/2\. Hawkeye 60/)
  assert.equal(await pick('Заточка').inputValue(), '3')
  await select(/1\. Hawkeye 60/)
  assert.equal(await pick('Soulshot · заряд душі').isChecked(), false)
  await jumpLevel(page, 78)
  assert.equal(await pick('Ring of Baium').isChecked(), true)
  assert.equal(await pick('Заточка').inputValue(), '10')
  assert.equal(await pick('Soulshot · заряд душі').isChecked(), false)
  await select(/2\. Sagittarius 78/)
  assert.equal(await pick('Ring of Baium').isChecked(), false)
  assert.equal(await pick('Заточка').inputValue(), '3')
  await button('План бафів').click()
  await button('Зберегти пачку').click()
  await button('Пачку збережено').waitFor()
  const saved = await readLibrary(page)
  assert.deepEqual(saved[0].build.jewelry, [6658])
  assert.deepEqual(saved[1].build.jewelry, [])
})
