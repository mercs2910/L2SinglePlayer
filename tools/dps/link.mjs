// Local, self-contained calculator pages. Never use the player's words in
// markup, filenames or the destination. Only the validated game plan travels.
import { createHash } from 'node:crypto'
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

export const planMarker = '<script type="application/json" id="aden-chat">null</script>'
const mainPage = new URL('../../../Aden-DPS.html', import.meta.url)
const dist = new URL('./dist/index.html', import.meta.url)

function readTemplate() {
  const sources = process.env.DPS_FILE ? [process.env.DPS_FILE] : [dist, mainPage]
  for (const file of sources) {
    if (!existsSync(file)) continue
    const html = readFileSync(file, 'utf8')
    if (html.includes(planMarker)) return html
  }
  throw new Error(
    'Не знайдено збірку Aden DPS із підтримкою посилань. Виконай npm run build у tools/dps.',
  )
}

export function writeLink(code, report) {
  const template = readTemplate()
  const content = JSON.stringify({ code, report }).replaceAll('<', '\\u003c')
  const html = template.replace(planMarker, () => planMarker.replace('null', () => content))
  const id = createHash('sha256').update(html).digest('hex').slice(0, 16)
  const fromProject = existsSync(mainPage)
  const output = resolve(
    process.env.ADEN_DPS_LINK_DIR ||
      fileURLToPath(
        new URL(fromProject ? '../../../outputs/aden-dps/' : './dist/builds/', import.meta.url),
      ),
  )
  const top = report.variants[0]
  const key = report.party ? 'party-' + top.characters.length : 'hero-' + top.characters[0].member.job
  const path = join(output, 'Aden-DPS-' + key + '-' + id + '.html')
  mkdirSync(output, { recursive: true })
  try {
    writeFileSync(path, html, { flag: 'wx', mode: 0o600 })
  } catch (error) {
    if (error.code !== 'EEXIST') throw error
    if (readFileSync(path, 'utf8') !== html)
      throw new Error('Цей файл уже змінено. Залишаю його без змін.')
  }
  const title = report.party ? 'Відкрити пачку в Aden DPS' : 'Відкрити білд в Aden DPS'
  const target = path
    .split('/')
    .map((part) => encodeURIComponent(part).replaceAll('(', '%28').replaceAll(')', '%29'))
    .join('/')
  return { path, url: pathToFileURL(path).href, markdown: '[' + title + '](' + target + ')' }
}
