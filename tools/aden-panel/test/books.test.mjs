import test from 'node:test'
import assert from 'node:assert/strict'
import { chromium } from 'playwright'
import { answer, world } from './fixtures.mjs'

const person = (name) => ({
  name,
  lvl: 61,
  human: false,
  cls: 'SILVER_RANGER',
  role: 'archer',
  race: 'ELF',
  clan: 'Pines',
  pvp: 0,
  pk: 0,
  adena: 600,
})
const clan = { name: 'Pines', leader: 'Rose', lvl: 3, rep: 1200, members: 2, pvp: 8, pk: 1, adena: 120 }

/** `data` is the world the page reads: a test changes it between two polls. `down` answers 503. */
async function open(t, { section, data = world(), down = false, native = false }) {
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  t.after(() => browser.close())
  const page = await browser.newPage({ viewport: { width: 1190, height: 710 } })
  const errors = [],
    net = { down }
  page.on('pageerror', (e) => errors.push(e.message))
  page.setDefaultTimeout(4500)
  await page.clock.install()
  if (native)
    await page.addInitScript(() => {
      window.messages = []
      window.webkit = { messageHandlers: { aden: { postMessage: (s) => window.messages.push(s) } } }
    })
  await page.route('**/*', (route) => {
    const url = new URL(route.request().url())
    if (url.pathname === '/aden.html') return route.fulfill({ path: 'dist/aden.html' })
    if (url.pathname === '/api/rank')
      return route.fulfill({
        json: {
          people: [person('Vega'), person('Rose')],
          clans: [clan],
          updated: Date.now(),
          keep: 600000,
        },
      })
    if (url.pathname === '/api/bots') return route.fulfill({ json: { bots: [], players: [] } })
    if (net.down) return route.fulfill({ status: 503, json: { error: 'unavailable' } })
    if (!answer(route, data)) return route.fulfill({ status: 404, body: '' })
  })
  t.after(() => assert.deepEqual(errors, []))
  await page.goto('http://127.0.0.1:8797/aden.html?player=42')
  const button = (name) => page.getByRole('button', { name, exact: true })
  const click = (name) => button(name).click()
  const card = (name) => page.getByRole('region', { name, exact: true })
  await click(section)
  if (section === 'Клани') await page.locator('tbody button').first().click()
  return { page, data, net, button, click, card, see: (text) => page.getByText(text).first().waitFor() }
}
/** Two sizes of the window: the page never scrolls sideways. ADEN_QA=<folder> keeps the pictures. */
async function fits(page, shot) {
  for (const [width, height] of [
    [640, 440],
    [700, 500],
    [2130, 1230],
    [1190, 710],
  ]) {
    await page.setViewportSize({ width, height })
    const wide = await page.evaluate(() =>
      [document.documentElement, ...document.querySelectorAll('main > section')]
        .filter((el) => el.scrollWidth > el.clientWidth)
        .map((el) => el.outerHTML.slice(0, 80)),
    )
    assert.deepEqual(wide, [], `${shot} ${width}x${height}`)
    if (process.env.ADEN_QA) await page.screenshot({ path: `${process.env.ADEN_QA}/${shot}-${width}.png` })
  }
}

test('clan card: facts, story, goal, people in order, log and the ways out', async (t) => {
  const { page, card, click, see } = await open(t, { section: 'Клани' })
  await page.getByRole('heading', { name: 'Pines', level: 1 }).waitFor()
  await see('Чесний')
  await see('«Слово дано — слово сдержано.»')
  await see('Збирають на 4 рівень клану')
  assert.match(await card('Ціль скарбниці').innerText(), /120\s000 з 650\s000 адени/)
  assert.equal(await page.getByRole('progressbar').getAttribute('aria-valuenow'), '120000')
  const facts = await card('Про клан').innerText()
  assert.match(facts, /Людей\s+2 з 20/)
  assert.match(facts, /Замок\s+Гіран/)
  assert.match(facts, /Війни\s+Oaks/)
  const rows = card('Люди клану').locator('tbody tr')
  assert.match(await rows.nth(0).innerText(), /Rose\s*лідер\s+77\s399\s+5/)
  assert.match(await rows.nth(1).innerText(), /Vega\s*офіцер/)
  await rows.nth(0).getByRole('img', { name: 'у грі' }).waitFor()
  await rows.nth(1).getByRole('img', { name: 'поза грою' }).waitFor()
  await see('Vega основала клан Pines')
  await fits(page, 'clan')
  await rows.nth(1).getByRole('button', { name: 'Vega' }).click()
  assert.equal(await page.getByLabel('Пошук', { exact: true }).inputValue(), 'Vega')
  await click('Клани')
  await page.getByLabel('Пошук', { exact: true }).fill('pin')
  await page.locator('tbody button').first().click()
  await click('До кланів')
  assert.equal(await page.getByLabel('Пошук', { exact: true }).inputValue(), 'pin')
  await page.locator('tbody button').first().click()
  await click('У рейтингу')
  assert.equal(await page.getByLabel('Усі клани').inputValue(), 'Pines')
})
test('clan goals are worded by kind, a clan without a story shows only facts, a gone clan leads back', async (t) => {
  const data = world()
  const card = data['clan?name=Pines']
  const { page, click, see } = await open(t, { section: 'Клани', data })
  await see('Чесний')
  for (const [kind, why, text, style = 'WAR'] of [
    ['SKILL:370:1', 'клан-скилл Clan Vitality 1 (Clan Oath)', 'Збирають на вміння клану Clan Vitality 1'],
    ['HALL:22', 'клан-холл Moonstone Hall (аукцион, ставка ~5)', 'Збирають на клан-хол Moonstone Hall'],
    ['CHEST', 'военная казна', 'Збирають на війну, найманців і підкуп'],
    ['CHEST', 'кошель', 'Збирають на підкуп нових людей', 'GREED'],
    ['NEW', 'что-то новое', 'что-то новое'],
  ]) {
    Object.assign(card, { style, goal: { kind, why, cost: 10, since: 0 } })
    await page.clock.runFor(30000)
    await see(text)
  }
  // The treasury holds more than the goal needs.
  assert.equal(await page.getByRole('progressbar').getAttribute('aria-valuenow'), '10')
  Object.assign(card, { style: '', motto: '', founder: '', founded: 0, officers: [], goal: null, log: [] })
  await page.clock.runFor(30000)
  await see(/120\s000 адени/)
  for (const name of ['Вдача', 'Ціль скарбниці', 'Події клану'])
    assert.equal(await page.getByRole('region', { name }).count(), 0)
  data['clan?name=Pines'] = { error: 'unknown' }
  await page.clock.runFor(30000)
  await see('Такого клану вже немає.')
  await click('До кланів')
  await page.locator('tbody button').first().waitFor()
})

test('diary: totals, two charts with gaps, days from the newest', async (t) => {
  const { page, card } = await open(t, { section: 'Щоденник' })
  const totals = await card('Rose: за весь час').innerText()
  for (const text of [
    /Днів у грі\s+3/,
    /Час у грі\s+7 год 20 хв/,
    /Рівні\s+\+4/,
    /Монстри\s+1\s180/,
    /Боси\s+1/,
    /Загибелі\s+4/,
  ])
    assert.match(totals, text)
  const level = page.getByRole('img', { name: /^Рівень за днями: .* — 71, .* — 74$/ })
  await level.waitFor()
  await page.getByRole('img', { name: /^Адена за днями: .* — 900\s000, .* — 1\s300\s000$/ }).waitFor()
  assert.equal(await level.locator('circle').count(), 3)
  // Days 4 and 3 back are neighbours, today is not joined with them.
  assert.equal(await level.locator('line[stroke-width="2"]').count(), 1)
  const points = await level
    .locator('circle')
    .evaluateAll((all) => all.map((el) => parseFloat(el.getAttribute('cx'))))
  assert.deepEqual(points, [2, 26, 98])
  await level.hover({ position: { x: 4, y: 20 } })
  assert.match(await card('Рівень за днями').locator('header').innerText(), /71/)
  const days = page.getByRole('region', { name: /^(Сьогодні, )?\d+ \S+$/ })
  assert.equal(await days.count(), 3)
  const today = await days.first().innerText()
  assert.match(today, /^Сьогодні, /)
  assert.match(today, /Рівень 73 → 74/)
  assert.match(today, /Адена 1\s300\s000 \(−200\s000\)/)
  assert.match(today, /Draconic Bow\s+48\s800\s000 адени/)
  assert.match(today, /дісталось Iris/)
  assert.doesNotMatch(today, /дісталось Rose/)
  assert.match(await days.nth(1).innerText(), /Cyrion\s+45 рівень/)
  await fits(page, 'diary')
})
test('diary of one day, empty and without a hero', async (t) => {
  const data = world()
  const diary = data['diary?player=42']
  diary.days = diary.days.slice(-1)
  const { page, see } = await open(t, { section: 'Щоденник', data })
  await see('Поки що один день. Графік ростиме щодня.')
  const chart = page.getByRole('img', { name: /^Рівень за днями: / })
  assert.equal(await chart.locator('circle').getAttribute('cx'), '50%')
  assert.equal(await chart.locator('line[stroke-width="2"]').count(), 0)
  await fits(page, 'diary-one')
  diary.days = []
  await page.clock.runFor(30000)
  await see('Щоденник почнеться, щойно ти пограєш.')
  data['diary?player=42'] = { error: 'offline', name: '', days: [] }
  await page.clock.runFor(30000)
  await see('Зайди в гру героєм, щоб побачити його щоденник.')
})

test('market: views, whole lots, comparison, search, grade and own deals', async (t) => {
  const data = world()
  const { lots } = data['market?player=42']
  const [bow] = lots[1].lines
  lots[1].lines.push({ ...bow, id: 1, name: 'Shining Arrow', enchant: 0, count: 700, grade: '' })
  const { page, click, see, button, card } = await open(t, { section: 'Ринок', data })
  // The hidden ranking keeps its own table.
  const market = card('Ринок')
  const rows = market.locator('tbody tr')
  await see('на 27% дорожче за орієнтир')
  assert.equal(await rows.count(), 3)
  assert.match(await rows.first().innerText(), /Coal\s+40\s+254 за шт\./)
  const whole = market.locator('tbody').nth(1)
  assert.match(await whole.innerText(), /Draconic Bow \+4 · грейд S/)
  assert.match(await whole.innerText(), /5\s000\s000 за весь лот\s+і ще Mithril Ore x200\s+твій лот/)
  assert.equal(await whole.locator('td[rowspan="2"]').count(), 3)
  assert.doesNotMatch(await whole.innerText(), /орієнтир/)
  assert.equal(await button('Купити чи виставити лот').count(), 0)
  await fits(page, 'market')
  const search = page.getByRole('textbox', { name: 'Пошук' })
  const grade = page.getByRole('combobox', { name: 'Грейд' })
  await search.fill('sylITH')
  assert.equal(await rows.count(), 1)
  await search.fill('shining')
  assert.equal(await rows.count(), 2)
  await search.fill('')
  await grade.selectOption('S')
  assert.equal(await market.locator('tbody').count(), 1)
  await grade.selectOption('B')
  await see('Нічого не знайдено.')
  await grade.selectOption('all')
  await click('Купують')
  await see('на 10% дешевше за орієнтир')
  assert.equal(await rows.count(), 1)
  await click('Мої лоти')
  await see('продаєш')
  await see('Vega забирає лот №880: ти віддаєш Coal x20, отримуєш 4 000 adena.')
  await fits(page, 'market-mine')
  const history = [
    [
      'swap with Orm on lot #7: you gave Coal, you got Bow +4.',
      'Обмін із Orm, лот №7: ти віддаєш Coal, отримуєш Bow +4.',
    ],
    [
      'swap, lot #7 of Orm: you got Bow, you gave Coal x2.',
      'Лот №7, власник Orm: ти отримуєш Bow, віддаєш Coal x2.',
    ],
    [
      'Orm offers for your lot #7: Coal x9 - Alt+B, Market, My lots.',
      'Orm пропонує за твій лот №7: Coal x9.',
    ],
    ['Orm declined your offer for lot #7: too low.', 'Orm відхиляє твою пропозицію за лот №7: too low.'],
    ['your offer for lot #7 of Orm is void: gone', 'Твоя пропозиція за лот №7 (Orm) більше не діє: gone'],
    [
      'your offer for lot #7 is over: the lot is sold.',
      'Твоя пропозиція за лот №7 закрита: the lot is sold.',
    ],
    ['Something new.', 'Something new.'],
  ]
  data['market?player=42'].history = Array.from({ length: 40 }, (_, i) => ({
    time: i,
    text: history[i % 7][0],
  }))
  await page.clock.runFor(30000)
  for (const [, uk] of history) await see(uk)
  // The deals below never squeeze the lots.
  const own = page.getByRole('region', { name: 'Лоти' })
  assert.equal(await own.evaluate((el) => el.scrollHeight - el.clientHeight), 0)
  const [top, below] = [await own.boundingBox(), await card('Мої угоди').boundingBox()]
  assert.ok(top.height > 40 && top.y + top.height <= below.y)
  data['market?player=42'] = { lots: [], history: [], prices: {}, names: {} }
  await page.clock.runFor(30000)
  await see('На ринку поки порожньо.')
  await click('Ціни')
  await see('Угод за адену ще не було. Ціни з’являться після перших продажів.')
})
test('market prices by day and the way to the board of the game', async (t) => {
  const { page, click, see, card } = await open(t, { section: 'Ринок', native: true })
  await click('Ціни')
  const chart = page.getByRole('img', { name: /^Середня ціна: Coal: .* — 200, .* — 225$/ })
  await chart.waitFor()
  assert.equal(await chart.locator('line[stroke-width="8"]').count(), 2)
  assert.match(await card('Ринок').locator('tbody tr').first().innerText(), /210\s+225\s+250\s+90/)
  await fits(page, 'market-prices')
  await page.getByRole('combobox', { name: 'Річ' }).selectOption('7577+4')
  await page.getByRole('img', { name: /^Середня ціна: Draconic Bow \+4: / }).waitFor()
  await see('Поки що один день. Графік ростиме щодня.')
  await page.getByRole('textbox', { name: 'Пошук' }).fill('coal')
  await chart.waitFor()
  await page.getByRole('textbox', { name: 'Пошук' }).fill('sylith')
  await see('Нічого не знайдено.')
  await click('Купити чи виставити лот')
  assert.deepEqual(await page.evaluate(() => window.messages), ['board'])
})

for (const [section, text] of [
  ['Клани', 'Чесний'],
  ['Щоденник', 'Рівень за днями'],
  ['Ринок', 'Sylith'],
])
  test(section + ': a failed first answer is retried, later the last data stays', async (t) => {
    const { page, net, click, see } = await open(t, { section, down: true })
    await see('Сервер не відповів. Можливо, він ще запускається.')
    net.down = false
    await click('Повторити')
    await see(text)
    net.down = true
    await page.clock.runFor(30000)
    await page.getByRole('alert').getByText('Показано останні дані.').waitFor()
    await see(text)
    net.down = false
    await click('Повторити')
    await page.getByRole('alert').waitFor({ state: 'detached' })
  })
