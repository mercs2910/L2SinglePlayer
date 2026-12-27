#!/usr/bin/env node
// Personal local entry point. The optional providers only translate the
// player's words into a short request. No web server, SDK or token handling.
import { spawnSync } from 'node:child_process'
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { join } from 'node:path'
import { tmpdir } from 'node:os'
import { fileURLToPath } from 'node:url'
import { db, initial, slots, lineage, takesNoSlot } from './src/engine.ts'
import { description, effectNote, skillLabel } from './src/format.ts'
import {
  modelPrompt,
  parseRequest,
  readCode,
  toCode,
  isCode,
  skillNames,
} from './src/advisor-request.ts'
import {
  actionSummary,
  battleText,
  fighterDps,
  memberText,
  planFor,
  removalLines,
  reportText,
} from './src/advisor-report.ts'
import { makeLink } from './link.mjs'

const usage = [
  'node advise.mjs "Лучник 78, БД, СвС, один хіл і один бафер"',
  'node advise.mjs --link "Пак, 2 лучники 78, танк 76, БД 77, добери до 2 сапортів, один хіл, максимум DPS"',
  'node advise.mjs --open "Пачка, танк 78, лучник 78, маг 78, ПП, бішоп, БД"',
  'node advise.mjs --brief \'ADEN1 {"job":92,"team":[[98,78],97,107,100]}\'',
  'node advise.mjs --skill "Chant of Victory"',
  'node advise.mjs --skill "берс варка" --level 48',
  'Без параметрів працює локально. Замість тексту можна передати - і подати запит на стандартний вхід.',
  '--link друкує посилання для чату, яке відкриває калькулятор із заповненим білдом. Додай --open для відкриття на Mac.',
  '--open відкриває попередній перегляд на Mac. --brief скорочує план для чату. --json повертає структуровану відповідь.',
  '--prompt показує інструкцію для чату. --codex або --claude викликає вибраний офіційний клієнт із твоїм входом і витрачає його ліміт.',
].join('\n')

function call(program, args, cwd, input = '', timeout = 120000) {
  const result = spawnSync(program, args, {
    cwd,
    input,
    timeout,
    encoding: 'utf8',
    maxBuffer: 1024 * 1024,
    shell: false,
  })
  if (result.error?.code === 'ENOENT')
    throw new Error('Не знайдено ' + program + '. Можна скористатися локальним підбором.')
  if (result.error?.code === 'ETIMEDOUT')
    throw new Error(program + ' не відповів вчасно. Повторних запитів не роблю.')
  if (result.error || result.status !== 0)
    throw new Error(
      'Не вдалося виконати ' +
        program +
        '. Перевір вхід у клієнті та доступний ліміт. Можна скористатися локальним режимом.',
    )
  return result
}

function interpret(provider, prompt) {
  const dir = mkdtempSync(join(tmpdir(), 'aden-advisor-'))
  try {
    const codex = provider === 'codex'
    const overrides = codex
      ? ['OPENAI_API_KEY', 'CODEX_API_KEY', 'OPENAI_BASE_URL', 'OPENAI_ORGANIZATION', 'CODEX_REMOTE']
      : [
          'ANTHROPIC_API_KEY',
          'ANTHROPIC_AUTH_TOKEN',
          'ANTHROPIC_BASE_URL',
          'CLAUDE_CODE_USE_BEDROCK',
          'CLAUDE_CODE_USE_VERTEX',
          'CLAUDE_CODE_USE_FOUNDRY',
          'CLAUDE_CODE_OAUTH_TOKEN',
        ]
    if (overrides.some((k) => process.env[k]))
      throw new Error(
        'У середовищі задано інший спосіб доступу до моделі. Щоб уникнути несподіваної оплати, запит не надіслано. Скористайся «Запит для чату».',
      )
    const status = call(
      provider,
      codex ? ['login', 'status'] : ['auth', 'status', '--json'],
      dir,
      '',
      15000,
    )
    if (codex) {
      if (!/logged in using chatgpt/i.test(status.stdout + status.stderr))
        throw new Error('Потрібен вхід у Codex через ChatGPT.')
    } else {
      let account
      try {
        account = JSON.parse(status.stdout)
      } catch {
        throw new Error('Не вдалося перевірити вхід у Claude Code.')
      }
      if (
        !account.loggedIn ||
        account.authMethod !== 'claude.ai' ||
        account.apiProvider !== 'firstParty' ||
        !account.subscriptionType
      )
        throw new Error('Потрібен вхід через підписку Claude у Claude Code.')
    }
    const args = codex
      ? [
          'exec',
          '--ephemeral',
          '--skip-git-repo-check',
          '--ignore-user-config',
          '--no-read-memories',
          '--no-subagents',
          '--web-search',
          'disabled',
          '--sandbox',
          'read-only',
          '--effort',
          'low',
          '--color',
          'never',
          '-',
        ]
      : [
          '--print',
          '--tools',
          '',
          '--strict-mcp-config',
          '--mcp-config',
          '{"mcpServers":{}}',
          '--disable-slash-commands',
          '--no-session-persistence',
          '--no-chrome',
          '--permission-mode',
          'dontAsk',
          '--output-format',
          'text',
          '--effort',
          'low',
          '--system-prompt',
          'Розбери ігровий опис. Відповідай одним рядком ADEN1 і JSON. Не використовуй інструментів.',
        ]
    const answer = call(provider, args, dir, prompt).stdout.trim()
    return readCode(answer)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}
function openPreview(code, link) {
  if (process.platform !== 'darwin')
    throw new Error('Встав рядок ADEN1 у «Підібрати білд» на сторінці калькулятора.')
  const target = link
    ? new URL(link.url)
    : [
        new URL('../../../Aden-DPS.html', import.meta.url),
        new URL('./dist/index.html', import.meta.url),
      ].find((url) => existsSync(url))
  if (!target) throw new Error('Не знайдено зібраний HTML.')
  if (!link) target.hash = 'aden=' + encodeURIComponent(code)
  call('/usr/bin/open', [target.href], fileURLToPath(new URL('.', import.meta.url)), '', 10000)
}
// Use the grants themselves. A class may receive several ranks at once, and
// a replacement tree can repeat inherited ranks before its class transfer.
function teaching(e) {
  const tree =
    e.category === 'debuff'
      ? 'inflicts'
      : e.category === 'support' || e.category === 'music'
        ? 'gives'
        : 'learn'
  const result = []
  for (const [key, c] of Object.entries(db.classes)) {
    const first = [1, 20, 40, 76][lineage(+key).length - 1]
    const grants = new Map()
    for (const [level, id, rank] of c[tree]) {
      if (id !== e.id) continue
      const at = Math.max(level, first)
      grants.set(at, Math.max(rank, grants.get(at) ?? 0))
    }
    if (grants.size)
      result.push({ job: +key, name: c.name, levels: [...grants].sort(([a], [b]) => a - b) })
  }
  return result
}
function lookup(text, level, json) {
  const list = [
    ...Object.values(db.effects),
    ...Object.entries(db.magic)
      .filter(([id]) => !db.effects[id])
      .map(([id, spell]) => ({
        id: +id,
        name: spell.name,
        category: 'spell',
        max: spell.reuse.length,
      })),
  ]
  const q = text.toLowerCase()
  const exact = list.filter((e) => String(e.id) === q || e.name.toLowerCase() === q)
  const rows = exact.length
    ? exact
    : skillNames.has(q)
      ? [db.effects[skillNames.get(q)]]
      : list.filter((e) => e.name.toLowerCase().includes(q) && !e.massOf)
  if (!rows.length) throw new Error('Уміння не знайдено.')
  const results = rows.slice(0, 12).map((e) => {
    const sources = teaching(e)
    const rank = sources.length
      ? Math.max(0, ...sources.flatMap((s) => s.levels.filter(([l]) => l <= level).map(([, n]) => n)))
      : e.max
    const missing = 'Ще недоступне на рівні ' + level
    if (e.category === 'spell') {
      const spell = db.magic[e.id]
      const power = spell.power.length === 1 ? spell.power[0] : spell.power[rank - 1]
      const details = rank
        ? 'Сила удару ' + power + ' · Базовий відкат ' + spell.reuse[rank - 1] / 1000 + ' с'
        : missing
      return {
        id: e.id,
        name: e.name,
        rank,
        slot: 'Магічна атака',
        details,
        sources,
        replaced: [],
        note:
          e.id === 49
            ? 'Лише проти нежиті.'
            : e.id === 11296
              ? 'При HP цілі понад 30% сила −30%. При HP до 30% включно під Seal of Judgment сила +15%.'
              : 'Пряма шкода по одному монстру.',
      }
    }
    const slot =
      e.category === 'debuff'
        ? 'Дебаф'
        : e.category === 'passive'
          ? 'Пасивне'
          : e.category === 'self'
            ? 'Власне'
            : e.category === 'music'
              ? 'Ритм'
              : takesNoSlot(e)
                ? 'Окремий ефект'
                : 'Баф'
    const details = rank ? description(null, e.id, rank) : missing
    const note = rank ? effectNote(e.id, rank) : ''
    const replaced = (e.pair?.replaces ?? []).map((id) => db.effects[id].name)
    return {
      id: e.id,
      name: skillLabel(e.id),
      rank,
      slot,
      details,
      note,
      sources,
      replaced,
      group: e.group,
    }
  })
  if (json) return console.log(JSON.stringify(results))
  for (const e of results) {
    const sources = e.sources
      .map((s) => s.name + ' ' + s.levels.map(([l, n]) => l + '→' + n).join(', '))
      .join(' / ')
    console.log(
      [
        e.id + ' ' + e.name,
        e.rank && 'ранг ' + e.rank,
        e.slot,
        e.details,
        e.note,
        sources && 'Рівень→ранг · ' + sources,
        e.replaced.length && 'Замінює ' + e.replaced.join(' + '),
        e.group,
      ]
        .filter(Boolean)
        .join(' · '),
    )
  }
}
async function main(words) {
  const flags = new Set()
  let rest = false,
    parts = []
  let level
  for (let i = 0; i < words.length; i++) {
    const arg = words[i]
    if (!rest && arg === '--level') {
      level = Number(words[++i])
      if (!Number.isInteger(level) || level < 1 || level > db.limits.MaximumPlayerLevel)
        throw new Error('Перевір рівень персонажа.')
      continue
    }
    if (!rest && arg === '--') {
      rest = true
      continue
    }
    if (!rest && arg.startsWith('--')) {
      if (
        ![
          '--open',
          '--link',
          '--brief',
          '--json',
          '--prompt',
          '--codex',
          '--claude',
          '--skill',
          '--help',
        ].includes(arg)
      )
        throw new Error('Невідомий параметр. Переглянь --help.')
      flags.add(arg)
    } else parts.push(arg)
  }
  if (!parts.length || flags.has('--help')) {
    console.log(usage)
    return
  }
  const raw = parts.join(' ')
  const text = (raw === '-' ? readFileSync(0, 'utf8') : raw).trim()
  if (!text || text.length > 6000) throw new Error('Потрібен запит довжиною до 6000 символів.')
  if (flags.has('--codex') && flags.has('--claude')) throw new Error('Вибери один клієнт.')
  if (flags.has('--skill'))
    return lookup(text, level ?? db.limits.MaximumPlayerLevel, flags.has('--json'))
  if (level !== undefined) throw new Error('Параметр --level працює лише з --skill.')
  if (flags.has('--prompt')) {
    console.log(modelPrompt(text, initial, []))
    return
  }
  const provider = flags.has('--codex') ? 'codex' : flags.has('--claude') ? 'claude' : null
  const r = {
    keep: false,
    ...(provider && !isCode(text)
      ? interpret(provider, modelPrompt(text, initial, []))
      : parseRequest(text, initial, [])),
  }
  const code = toCode(r)
  const report = planFor(initial, [], r)
  const link = flags.has('--link') ? await makeLink(code, report.party) : undefined
  if (flags.has('--json')) {
    const { compared, party, conditions, variants } = report
    console.log(
      JSON.stringify({
        code,
        link,
        party,
        compared,
        conditions,
        variants: variants.map((v) => ({
          score: v.score,
          fighterDps: party ? fighterDps(v) : undefined,
          supports: v.extra,
          actions: v.actions,
          shared: v.common,
          members: v.characters.map(({ member, role, result }) => ({
            ...member,
            role,
            slots: slots(result.build),
            baseDps: result.baseAverage,
            dps: result.average,
            activeDps: result.dps,
            order: result.priorities,
            build: result.build,
          })),
        })),
      }),
    )
  } else if (link) {
    console.log(link.markdown)
    const top = report.variants[0]
    const dps = report.party ? fighterDps(top)?.after : top.characters[0].result.average
    console.log(top.characters.map((c) => memberText(c.member)).join(' · '))
    if (!report.party && top.extra.length) console.log(top.extra.map(memberText).join(' · '))
    const first = top.characters[0]
    console.log(memberText(first.member) + ' · ' + battleText(first.result.build))
    if (report.party) console.log(report.conditions[0] + ' · Перевірено складів · ' + report.compared)
    if (dps !== undefined)
      console.log(
        (report.party ? 'DPS бійців' : 'Середній DPS') +
          ' · ' +
          dps.toLocaleString('uk-UA', { maximumFractionDigits: 1 }),
      )
    if (flags.has('--brief')) console.log(reportText(report, 0, true))
    else if (top.actions) console.log([actionSummary(top), ...removalLines(top)].join('\n'))
  } else {
    console.log(reportText(report, 0, flags.has('--brief')))
    console.log('\n' + code)
  }
  if (flags.has('--open')) openPreview(code, link)
}
try {
  await main(process.argv.slice(2))
} catch (err) {
  console.error(err.message)
  process.exitCode = 1
}
