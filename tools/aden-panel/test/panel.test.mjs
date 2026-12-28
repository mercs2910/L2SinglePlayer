import test from 'node:test'
import assert from 'node:assert/strict'
import { chromium } from 'playwright'
import { readFile } from 'node:fs/promises'
import { empty, filterPeople, filterClans, ordered } from '../src/data.ts'

const person = {
  name: 'Vega',
  lvl: 61,
  human: false,
  cls: 'SILVER_RANGER',
  role: 'archer',
  race: 'ELF',
  clan: 'Pines',
  pvp: 0,
  pk: 1,
  adena: 600,
}
const hero = {
  ...person,
  name: 'Rose',
  lvl: 76,
  human: true,
  race: 'HUMAN',
  cls: 'SAGITTARIUS',
  pvp: 8,
  pk: 0,
  adena: 2500,
}
const clan = { name: 'Pines', leader: 'Rose', lvl: 3, rep: 1200, members: 2, pvp: 8, pk: 1, adena: 120 }
const people = [person, hero]
const presence = { name: 'Vega', hp: 97, x: 1, y: 2, z: 3, mode: 'HUNT' }
test('online only, human and bot filters, case folding and PvP exclusions', () => {
  const online = new Map([[presence.name, presence]])
  const filter = (f, key = 'lvl') => filterPeople(people, { ...empty, ...f }, online, key)
  assert.deepEqual(filter({ who: 'live' }), [hero])
  assert.deepEqual(filter({ who: 'bots' }), [person])
  assert.deepEqual(filter({ online: true }), [person])
  assert.deepEqual(filter({ race: 'ELF', role: 'archer', query: 'rAnGer' }), [person])
  assert.deepEqual(filter({ clan: 'Pines', query: 'ros' }), [hero])
  assert.deepEqual(filter({ cls: 'SAGITTARIUS', race: 'ELF' }), [])
  assert.deepEqual(filter({}, 'pvp'), [hero])
  assert.deepEqual(filter({}, 'pk'), [person])
  assert.deepEqual(filterClans([clan], 'ros'), [clan])
})
test('ranking order, clan tie breakers, and non-destructive sorting', () => {
  assert.deepEqual(ordered(people, { key: 'lvl', desc: true }), [hero, person])
  assert.deepEqual(ordered(people, { key: 'adena', desc: false }), [person, hero])
  assert.deepEqual(people, [person, hero])
  const other = { ...clan, name: 'Bee', rep: 1400 }
  assert.deepEqual(ordered([clan, other], { key: 'lvl', desc: true }), [other, clan])
})

async function open(t, failed = false) {
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  t.after(() => browser.close())
  const page = await browser.newPage({ viewport: { width: 1190, height: 710 } })
  const errors = [],
    requests = []
  page.on('pageerror', (e) => errors.push(e.message))
  page.setDefaultTimeout(4500)
  await page.addInitScript(() => {
    window.messages = []
    window.webkit = { messageHandlers: { aden: { postMessage: (s) => window.messages.push(s) } } }
  })
  await page.route('**/*', async (route) => {
    const req = route.request(),
      u = new URL(req.url())
    if (u.origin !== 'http://127.0.0.1:8797' || req.method() !== 'GET') {
      requests.push(req.method() + ' ' + u.href)
      return route.abort()
    }
    if (u.pathname === '/api/rank') {
      if (failed) {
        failed = false
        return route.fulfill({ status: 503, json: { error: 'unavailable' } })
      }
      return route.fulfill({ json: { people, clans: [clan], updated: Date.now(), keep: 600000 } })
    }
    if (u.pathname === '/api/bots') return route.fulfill({ json: { bots: [presence], players: [] } })
    if (u.pathname === '/api/rank/history') return route.fulfill({ json: { days: [] } })
    if (u.pathname === '/aden.html') return route.fulfill({ path: 'dist/aden.html' })
    if (u.pathname === '/aden-dps.html') return route.fulfill({ path: '../dps/dist/index.html' })
    return route.fulfill({
      contentType: 'text/html',
      body: '<h1>Квесты</h1><a href="index.html?goto=12,22,30">go</a>',
    })
  })
  t.after(() => {
    assert.deepEqual(errors, [])
    assert.deepEqual(requests, [])
  })
  await page.goto('http://127.0.0.1:8797/aden.html')
  const button = (name) => page.getByRole('button', { name, exact: true })
  const click = (name) => button(name).click()
  return { page, button, click }
}
test('the game panel recovers after a failed fetch, stays responsive and uses the native bridge', async (t) => {
  const { page, click } = await open(t, true)
  await click('Повторити')
  await page.getByRole('heading', { name: 'Рейтинг героїв' }).waitFor()
  assert.match(await page.locator('tbody tr').first().innerText(), /Rose/)
  for (const [width, height] of [
    [640, 440],
    [820, 570],
    [1150, 690],
    [2130, 1230],
  ]) {
    await page.setViewportSize({ width, height })
    assert.ok(
      await page.evaluate(
        () =>
          document.documentElement.scrollWidth <= innerWidth &&
          document.documentElement.scrollHeight <= innerHeight,
      ),
    )
    assert.equal(await page.getByText('Усі стовпці').isVisible(), width < 1057)
    assert.ok(await page.getByRole('region', { name: 'Результати' }).evaluate((el) => el.clientHeight >= 100))
  }
  await click('Розгорнути')
  await click('Закрити панель')
  await click('Ігрова дошка')
  assert.deepEqual(await page.evaluate(() => window.messages), ['maximize', 'close', 'board'])
})
test('clan members, text search, player detail and back from map keep selection', async (t) => {
  const { page, click } = await open(t)
  await click('Клани')
  await page.locator('tbody button').first().click()
  await page.getByRole('heading', { name: 'Рейтинг героїв' }).waitFor()
  assert.equal(await page.getByLabel('Усі клани').inputValue(), 'Pines')
  await page.getByLabel('Пошук', { exact: true }).fill('Vega')
  assert.equal(await page.locator('tbody tr').count(), 1)
  await page.locator('tbody button').first().click()
  await click('На мапі')
  assert.equal(await page.locator('iframe').getAttribute('src'), 'index.html?who=Vega')
  await click('Назад')
  assert.equal(await page.getByLabel('Пошук', { exact: true }).inputValue(), 'Vega')
  await page.getByText('HP 97%', { exact: false }).waitFor()
  await click('Квести')
  await page.frameLocator('iframe[title="Квести"]').getByText('go').click()
  assert.equal(await page.locator('iframe').getAttribute('src'), '/index.html?goto=12,22,30')
})
test('built calculator calculates effects and survives a round trip through the statistics page', async (t) => {
  await readFile('../dps/dist/index.html')
  const { page, click } = await open(t)
  await click('Калькулятор')
  const frame = page.frameLocator('iframe[title="Калькулятор білдів"]')
  const output = frame.locator('output').first()
  const baseline = await output.innerText()
  const buff = frame.getByRole('button', { name: 'Improved Critical Attack', exact: true })
  await buff.click()
  const next = await output.innerText()
  assert.notEqual(baseline, next)
  await click('Статистика')
  await page.getByText('Раси Адена').waitFor()
  await click('Калькулятор')
  assert.equal(await output.innerText(), next)
  assert.equal(await buff.getAttribute('aria-pressed'), 'true')
})
