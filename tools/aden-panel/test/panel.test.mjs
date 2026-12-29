import test from 'node:test'
import assert from 'node:assert/strict'
import { chromium } from 'playwright'
import { readFile } from 'node:fs/promises'
import { answer, world } from './fixtures.mjs'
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

async function open(t, failed = false, party = null) {
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  t.after(() => browser.close())
  const page = await browser.newPage({ viewport: { width: 1190, height: 710 } })
  const aden = world()
  aden.today = { ...aden['today?player=42'], error: 'offline', hero: null, crew: [], goal: null, day: null }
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
    if (answer(route, aden)) return
    if (party && u.pathname === '/api/party-build') {
      if (u.search !== '?player=42') requests.push(u.href)
      return route.fulfill({ json: party })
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
  await page.goto('http://127.0.0.1:8797/aden.html' + (party ? '?player=42' : ''))
  const button = (name) => page.getByRole('button', { name, exact: true })
  const click = (name) => button(name).click()
  await page.getByText('Що нового у світі').first().waitFor()
  await click('Рейтинг')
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
  await page.getByRole('heading', { name: 'Pines', level: 1 }).waitFor()
  await page.getByText('Слово дано — слово сдержано.', { exact: false }).waitFor()
  await click('У рейтингу')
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

test('Alt+B uses the selected character, keeps separate drafts and sends the actual party to the advisor', async (t) => {
  const player = {
    id: 42,
    name: 'Rose',
    job: 9,
    level: 74,
    tattoos: { STR: 4, DEX: 2, INT: 0, WIT: 0 },
    night: false,
    hp: 82,
    equipment: [{ name: 'Draconic Bow', slot: 'rhand', id: 7577, enchant: 7 }],
    armor: 57,
    armorType: 'LIGHT',
    weaponType: 'BOW',
    shield: false,
    shots: true,
    spellshot: 0,
    skills: [
      { id: 239, name: 'Expertise', rank: 5, passive: true },
      { id: 208, name: 'Bow Mastery', rank: 35, passive: true },
    ],
    effects: [{ id: 11004, name: 'Improved Critical Attack', rank: 5, debuff: false }],
  }
  const party = {
    self: 42,
    members: [
      player,
      {
        ...player,
        id: 74,
        name: 'Iris',
        level: 72,
        equipment: [{ name: 'Bow', slot: 'rhand', id: 286, enchant: 1 }],
      },
      {
        ...player,
        id: 13,
        name: 'Zephyr',
        job: 34,
        level: 73,
        weaponType: 'DUAL',
        equipment: [{ name: 'Dual', slot: 'rhand', id: 6580, enchant: 4 }],
        skills: [{ id: 11033, rank: 4, name: 'Rhythm of Critical', passive: false }],
      },
    ],
  }
  const { page, click } = await open(t, false, party)
  await page.evaluate(() => localStorage.setItem('aden-dps-1', '{"existing":true}'))
  await click('Калькулятор')
  const frame = page.frameLocator('iframe[title="Калькулятор білдів"]')
  const button = (name) => frame.getByRole('button', { name, exact: true })
  const wait = (text) => frame.getByText(text).first().waitFor()
  await wait(/Rose · Hawkeye 74/)
  await button('Iris · 72').waitFor()
  assert.equal(await frame.getByLabel('Заточка', { exact: true }).inputValue(), '7')
  await frame.locator('summary').filter({ hasText: 'З гри' }).click()
  await wait('Bow Mastery · 35')
  await wait('Improved Critical Attack · 5')
  if (process.env.ADEN_QA) await page.screenshot({ path: process.env.ADEN_QA + '/import.png' })
  await page.setViewportSize({ width: 650, height: 490 })
  assert.ok(await frame.locator('html').evaluate((element) => element.scrollWidth <= element.clientWidth))
  await page.setViewportSize({ width: 1190, height: 710 })
  await button('Iris · 72').click()
  await wait(/Iris · Hawkeye 72/)
  assert.equal(await frame.getByLabel('Заточка', { exact: true }).inputValue(), '1')
  await button('Підібрати білд').click()
  await wait('Учасники · 3/9')
  for (const n of ['Rose', 'Iris', 'Zephyr']) await wait(new RegExp('«' + n + '»'))
  await button('Підібрати').click()
  await wait('Бафи для пачки')
  await button('Закрити підбір').click()
  await button('Rose · 74').click()
  await button('Зняти Improved Critical Attack').click()
  await wait('Чернетка · Rose')
  player.equipment[0].enchant = 13
  await click('Статистика')
  await click('Калькулятор')
  await wait('Чернетка · Rose')
  await button('Взяти з гри').click()
  await wait(/Draconic Bow.*\+13/)
  await button('Зняти Improved Critical Attack').waitFor()
  await button('Моя чернетка').click()
  await wait('Чернетка · Rose')
  assert.equal(await frame.getByLabel('Заточка', { exact: true }).inputValue(), '7')
  assert.equal(await button('Зняти Improved Critical Attack').count(), 0)
  assert.equal(await page.evaluate(() => localStorage.getItem('aden-dps-1')), '{"existing":true}')
  await button('Взяти з гри').click()
  await button('Iris · 72').click()
  await wait(/Iris · Hawkeye 72/)
  party.members = [player]
  // A party change needs no click. The selected player's absence restores the owner.
  await frame
    .getByText(/Rose · Hawkeye 74/)
    .first()
    .waitFor({ timeout: 12000 })
  assert.equal(await button('Iris · 72').count(), 0)
  party.members = []
  party.error = 'offline'
  await button('Оновити').click()
  await wait(/Персонаж поза грою/)
  await button('Вручну').click()
  await wait('Ручний білд')
  party.members = [player]
  delete party.error
  await page.reload()
  await click('Калькулятор')
  await wait(/Draconic Bow.*\+13/)
  await button('Моя чернетка').click()
  await wait('Чернетка · Rose')
  assert.equal(await frame.getByLabel('Заточка', { exact: true }).inputValue(), '7')
})
