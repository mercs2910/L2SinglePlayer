import test from 'node:test'
import assert from 'node:assert/strict'
import { chromium } from 'playwright'
import { answer, world } from './fixtures.mjs'

const translated = { title: 'Пісня над темною водою', text: 'У затінку колодязя Ґірана.' }
/** `net.down` breaks the pages' addresses, `net.post` answers the translation request. */
async function open(t, { data = world(), down = false, player = 42, clock = false } = {}) {
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  t.after(() => browser.close())
  const page = await browser.newPage({ viewport: { width: 1190, height: 710 } })
  const net = { data, down, post: { ok: true }, asked: [] }
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))
  page.setDefaultTimeout(8000)
  if (clock) await page.clock.install()
  await page.route('**/*', async (route) => {
    const req = route.request(),
      { pathname } = new URL(req.url())
    if (pathname === '/aden.html') return route.fulfill({ path: 'dist/aden.html' })
    if (pathname === '/api/aden/chronicle/translate') {
      net.asked.push([req.method(), req.headers()['x-aimap'], req.postDataJSON()])
      return route.fulfill({ json: net.post })
    }
    if (pathname.startsWith('/api/aden/') && net.down) return route.fulfill({ status: 503, json: {} })
    if (answer(route, net.data)) return
    if (pathname === '/api/rank')
      return route.fulfill({
        json: {
          people: ['Vega', 'Rose'].map((name) => ({
            name,
            lvl: 61,
            human: false,
            cls: 'SILVER_RANGER',
            role: 'archer',
            race: 'ELF',
            clan: 'Pines',
            pvp: 0,
            pk: 0,
            adena: 1,
          })),
          clans: [],
          updated: Date.now(),
          keep: 600000,
        },
      })
    if (pathname === '/api/bots') return route.fulfill({ json: { bots: [], players: [] } })
    return route.fulfill({ contentType: 'text/html', body: '<h1>map</h1>' })
  })
  t.after(() => assert.deepEqual(errors, []))
  await page.goto('http://127.0.0.1:8797/aden.html' + (player ? '?player=' + player : ''))
  const click = (name, root = page) => root.getByRole('button', { name, exact: true }).first().click()
  const card = (name) => page.getByRole('region', { name, exact: true })
  const wait = (text, root = page) => root.getByText(text).first().waitFor()
  const title = (name) => page.getByRole('heading', { level: 1, name, exact: true }).waitFor()
  return { page, net, click, card, wait, title }
}
async function fits(page, name) {
  for (const [width, height] of [
    [640, 440],
    [700, 500],
    [1190, 710],
    [2130, 1230],
  ]) {
    await page.setViewportSize({ width, height })
    const wide = await page.evaluate(() =>
      [document.documentElement, ...document.querySelectorAll('main, main *')]
        .filter((el) => el.scrollWidth > el.clientWidth + 1 && getComputedStyle(el).overflowX !== 'visible')
        .map((el) => el.tagName + ' ' + el.textContent.slice(0, 40)),
    )
    assert.deepEqual(wide, [], name + ' ' + width)
    if (process.env.ADEN_QA) await page.screenshot({ path: `${process.env.ADEN_QA}/${name}-${width}.png` })
  }
  await page.setViewportSize({ width: 1190, height: 710 })
}

test('today shows the hero, the crew and the world, and its buttons lead on', async (t) => {
  const { page, click, card, wait, title } = await open(t)
  await wait('Hawkeye, 74 рівень', card('Герой'))
  const hero = (await card('Герой').innerText()).replace(/\s+/g, ' ')
  for (const text of ['37,4%', '82%', '55%', '1 300 000', 'Pines', 'Dragon Valley', '1 год 5 хв', '150'])
    assert.ok(hero.includes(text), text + ' in ' + hero)
  assert.match(hero, /Нових рівнів 1 .*Смертей 0 Зміна адени [-−]200 000 Найкраща знахідка: Draconic Bow/)
  assert.match(await card('Ціль вечора').innerText(), /76 рівень\s*40%/)
  assert.match(await card('Загін').innerText(), /Ірис[^]*Закінчується: соски, стріли[^]*Зефір[^]*загинув/)
  assert.match(await card('Куди піти').innerText(), /71–76 рівень[^]*Боси[^]*78 рівень/)
  assert.match(await card('Найближча облога').innerText(), /Гіран[^]*через 2 д [34] год/)
  assert.match(await card('Що нового у світі').innerText(), /Vega, Orm[^]*Iris: получила[^]*Песня над/)
  await fits(page, 'today')
  await click('На мапі', card('Куди піти'))
  assert.equal(await page.locator('iframe').getAttribute('src'), 'index.html?goto=73024,118485,-3720')
  for (const [link, name] of [
    ['Весь щоденник', 'Щоденник'],
    ['Усі облоги', 'Облоги'],
    [/Песня над/, 'Літопис'],
  ]) {
    await click('Сьогодні')
    await page.getByRole('main').getByRole('button', { name: link }).click()
    await title(name)
  }
})
test('today without a hero keeps only the world, and quiet blocks take no space', async (t) => {
  const data = world()
  const full = data['today?player=42']
  data.today = {
    ...full,
    error: 'offline',
    hero: null,
    crew: [],
    goal: null,
    day: null,
    places: [],
    bosses: [],
  }
  const { page, net, card, wait } = await open(t, { data, player: 0 })
  await wait('Твого героя зараз немає у грі')
  for (const name of ['Герой', 'Загін', 'Ціль вечора', 'Куди піти']) assert.equal(await card(name).count(), 0)
  await wait('Гіран', card('Найближча облога'))
  if (process.env.ADEN_QA) await page.screenshot({ path: process.env.ADEN_QA + '/offline.png' })
  net.data.today = { ...full, crew: [], goal: null, day: null, siege: null, events: [], chapter: null }
  await page.reload()
  await wait('Ти зараз без загону.')
  await wait('Обери її у «Штабі загону»')
  await wait('Сьогодні пригод ще не було.')
  for (const name of ['Найближча облога', 'Що нового у світі']) assert.equal(await card(name).count(), 0)
})
test('a failed first request can be repeated, a later failure keeps the old data', async (t) => {
  const { page, net, click, wait } = await open(t, { down: true, clock: true })
  for (const [name, text] of [
    ['Сьогодні', 'Hawkeye, 74 рівень'],
    ['Літопис', 'В тени колодца Гирана…'],
    ['Облоги', 'Іде облога'],
  ]) {
    net.down = true
    await click(name)
    await wait('Сервер не відповів')
    net.down = false
    await click('Повторити')
    await wait(text)
    net.down = true
    await page.clock.runFor(31_000)
    await wait('Показано останні дані')
    await wait(text)
    net.down = false
    await click('Повторити')
    await page.getByRole('alert').waitFor({ state: 'detached' })
  }
})
test('sieges name owners and sides, count down and open clans', async (t) => {
  const data = world()
  data.sieges.castles.push({
    id: 9,
    name: 'Schuttgart',
    owner: '',
    start: Date.now() - 1000,
    on: false,
    open: false,
    attackers: [],
    defenders: [],
  })
  const { page, click, card, wait, title } = await open(t, { data, clock: true })
  await click('Облоги')
  await wait(/через 2 д 3 год/, card('Гіран'))
  assert.match(await card('Гіран').innerText(), /Реєстрація відкрита[^]*Pines[^]*Oaks[^]*Pines/)
  assert.match(await card('Глудіо').innerText(), /Реєстрація закрита[^]*Іде облога[^]*Без власника/)
  await wait('Дату ще не призначено', card('Шутгарт'))
  await fits(page, 'sieges')
  await page.clock.runFor(3_700_000)
  await wait(/через 2 д 2 год/, card('Гіран'))
  await click('Oaks', card('Глудіо'))
  await title('Oaks')
})
test('chronicle keeps the chosen chapter, shows text as text and leads to heroes', async (t) => {
  const { page, net, click, card, wait } = await open(t, { clock: true })
  await click('Літопис')
  await wait('Второй абзац <b>без разметки</b>.', card('Песня над тёмной водой'))
  assert.equal(await page.getByRole('article').locator('p').count(), 2)
  await wait('Дыхание Шилен', card('Нитки історії'))
  await wait('Iris: получила вторую профессию', card('Чекає на нову главу'))
  await fits(page, 'chronicle')
  const { chapters } = net.data.chronicle
  chapters.unshift({ ...chapters[0], n: 3, time: Date.now(), title: 'Третья' })
  await page.clock.runFor(31_000)
  await wait('3. Третья')
  await card('Песня над тёмной водой').waitFor()
  await page.getByRole('button', { name: /Перший шепіт/ }).click()
  await wait('Початок українською.')
  await page.getByText('Оригінал', { exact: true }).click()
  await wait('Начало.', card('Первый шёпот'))
  await page.getByText('Українською', { exact: true }).click()
  await wait('Початок українською.', card('Перший шепіт'))
  await page.getByRole('button', { name: /Песня над/ }).click()
  await click('Vega')
  await page.getByRole('heading', { name: 'Рейтинг героїв' }).waitFor()
  assert.equal(await page.getByLabel('Пошук', { exact: true }).inputValue(), 'Vega')
})
test('chronicle without chapters opens with the prologue', async (t) => {
  const data = world()
  Object.assign(data.chronicle, { chapters: [], threads: [], events: [] })
  const { click, card, wait } = await open(t, { data })
  await click('Літопис')
  await wait('Когда погасли звёзды…', card('Хроника Пробуждённых'))
})
test('a chapter is translated on request, a busy or failed translation can be repeated', async (t) => {
  const { page, net, click, wait } = await open(t, { clock: true })
  const ask = 'Перекласти українською'
  await click('Літопис')
  const story = net.data.chronicle
  const time = story.chapters[0].time
  net.post = { ok: false, error: 'busy' }
  await click(ask)
  await wait('ШІ зараз зайнятий. Спробуй за хвилину.')
  assert.deepEqual(net.asked, [['POST', '1', { time }]])

  net.post = { ok: true }
  story.translating = [time]
  await click(ask)
  await wait('Перекладаємо…')
  assert.equal(await page.getByRole('button', { name: ask }).count(), 0)
  await page.clock.runFor(3100)
  await wait('Перекладаємо…')
  story.translating = []
  await page.clock.runFor(3100)
  await wait('Перекласти не вдалося. Спробуй ще раз.')
  if (process.env.ADEN_QA) await page.screenshot({ path: process.env.ADEN_QA + '/failed.png' })

  story.translating = [time]
  await click(ask)
  await wait('Перекладаємо…')
  story.translating = []
  story.chapters[0].uk = translated
  await page.clock.runFor(3100)
  await wait(translated.text)
  await wait('2. ' + translated.title)
  assert.equal(await page.getByRole('main').getByRole('status').count(), 0)
})
test('a chapter written in Ukrainian offers no translation', async (t) => {
  const data = world()
  data.chronicle.chapters[0].text = 'Біля стін Гірана дзвеніла сталь.'
  const { page, wait, click } = await open(t, { data })
  await click('Літопис')
  await wait('Біля стін Гірана дзвеніла сталь.')
  assert.equal(await page.getByRole('button', { name: 'Перекласти українською' }).count(), 0)
  assert.equal(await page.locator('article[lang="uk"]').count(), 1)
})
test('a translation that was running before the page opened reports its failure too', async (t) => {
  const { page, net, click, wait } = await open(t, { clock: true })
  net.data.chronicle.translating = [net.data.chronicle.chapters[0].time]
  await click('Літопис')
  await wait('Перекладаємо…')
  net.data.chronicle.translating = []
  await page.clock.runFor(3100)
  await wait('Перекласти не вдалося')
  net.post = { ok: false, error: 'unknown' }
  await click('Перекласти українською')
  await wait('Перекласти не вдалося')
})
