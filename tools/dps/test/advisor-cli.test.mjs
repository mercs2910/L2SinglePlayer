import test from 'node:test'
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdtempSync, rmSync, readFileSync, existsSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { tmpdir } from 'node:os'

const run = (args, env = {}, input = '') =>
  spawnSync(process.execPath, ['advise.mjs', ...args], { env, encoding: 'utf8', input, timeout: 10000 })

test('local terminal, lookup and machine-readable results have the same priorities as HTML', () => {
  const a = run(['--brief', '-'], {}, 'Лучник 78, BD, SVS, один хіл і один бафер')
  assert.equal(a.status, 0, a.stderr)
  assert.match(a.stdout, /1\. Chant of Victory/)
  const code = a.stdout.trim().split('\n').at(-1)
  assert.ok(code.startsWith('ADEN1 '))
  const b = run(['--json', code])
  const o = JSON.parse(b.stdout)
  assert.equal(o.compared, 9)
  assert.ok(o.variants[0].members[0].build.buffs[1363])
  assert.equal(o.variants[0].members[0].order[0].id, 1363)
  assert.match(run(['--skill', '1363']).stdout, /Chant of Victory.*Warcryer.*MULTI_BUFF/)
  assert.equal(run(['--json', 'ADEN1 {"free":1000}']).status, 1)
  assert.equal(run(['--codex', '--claude', 'не надсилати']).status, 1)
})

test('terminal party results include comparable DPS for original fighters and each member', () => {
  const response = run(['--json', 'Пак, 2 лучники 78, танк 76, БД 77, один хіл, варк 77 чи ПП 78'])
  assert.equal(response.status, 0, response.stderr)
  const report = JSON.parse(response.stdout)
  assert.equal(report.compared, 6)
  for (const { fighterDps, members } of report.variants) {
    assert.equal(fighterDps.count, 2)
    assert.equal(fighterDps.before, members[0].baseDps + members[1].baseDps)
    assert.equal(fighterDps.after, members[0].dps + members[1].dps)
    assert.ok(fighterDps.gain > 0)
  }
})

function stub(t, provider) {
  const dir = mkdtempSync(join(tmpdir(), 'aden-test-'))
  t.after(() => rmSync(dir, { recursive: true, force: true }))
  const file = join(dir, 'record')
  const command = join(dir, provider)
  // PATH contains *only* fixtures. Production CLIs and network are never used.
  writeFileSync(
    command,
    [
      '#!/bin/sh',
      'set -eu',
      'case "$1" in',
      'login) echo "$MOCK_STATUS" >&2; exit 0;;',
      'auth) echo "$MOCK_STATUS"; exit 0;;',
      'esac',
      'echo "$PWD" > "$MOCK_LOG"',
      'echo "$*" >> "$MOCK_LOG"',
      '/bin/cat >> "$MOCK_LOG"',
      'echo "$MOCK_RESPONSE"',
    ].join('\n'),
    { mode: 0o700 },
  )
  const env = {
    PATH: dir,
    MOCK_LOG: file,
    MOCK_STATUS:
      provider === 'codex'
        ? 'Logged in using ChatGPT'
        : '{"loggedIn":true,"authMethod":"claude.ai","apiProvider":"firstParty","subscriptionType":"max"}',
    MOCK_RESPONSE: 'ADEN1 {"members":[[90,78],[92,78],[98,78],[107,78]],"mode":"fixed"}',
  }
  return { dir, file, env }
}
for (const provider of ['codex', 'claude']) {
  test(
    provider +
      ' accepts official-client text via stdin only, rejects untrusted output and paid API overrides',
    (t) => {
      const { dir, file, env } = stub(t, provider)
      const input = 'Тест пачки $(touch ' + join(dir, 'unexpected') + ')'
      const args = ['--' + provider, '--json', '-']
      const reject = run(
        args,
        {
          ...env,
          MOCK_STATUS: provider === 'claude' ? '{"authMethod":"api_key"}' : 'Logged in using an API key',
        },
        input,
      )
      assert.equal(reject.status, 1)
      assert.ok(!existsSync(file))
      assert.equal(
        run(
          args,
          { ...env, [provider === 'claude' ? 'ANTHROPIC_API_KEY' : 'OPENAI_API_KEY']: 'unused' },
          input,
        ).status,
        1,
      )
      assert.ok(!existsSync(file))
      const local = run(args, env, 'ADEN1 {"team":[116]}')
      assert.equal(local.status, 0, local.stderr)
      assert.ok(!existsSync(file))
      const a = run(args, env, input)
      assert.equal(a.status, 0, a.stderr)
      const plan = JSON.parse(a.stdout)
      assert.equal(plan.party, true)
      assert.equal(plan.variants[0].members.length, 4)
      const log = readFileSync(file, 'utf8')
      assert.ok(log.includes(input))
      assert.ok(!existsSync(join(dir, 'unexpected')))
      assert.ok(!existsSync(log.split('\n')[0]))
      const flags = log.split('\n')[1]
      assert.ok(!flags.includes('Тест пачки'))
      assert.ok(
        flags.includes(provider === 'claude' ? '--no-session-persistence' : '--sandbox read-only'),
      )
      assert.ok(
        flags.includes(provider === 'claude' ? '--tools  --strict-mcp-config' : '--no-subagents'),
      )
      assert.ok(!log.includes('server.json'))
      const bad = run(args, { ...env, MOCK_RESPONSE: 'ADEN1 {"command":"unsafe"}' }, input)
      assert.equal(bad.status, 1)
      assert.match(bad.stderr, /Невідома умова/)
    },
  )
}

test('a chat link is stable, local and independent of future commands or raw user text', (t) => {
  const dir = mkdtempSync(join(tmpdir(), 'aden link (посилання)-'))
  t.after(() => rmSync(dir, { recursive: true, force: true }))
  const env = { ADEN_DPS_LINK_DIR: dir }
  const input = 'Лучник 78, ПП, бішоп, СвС, БД'
  const out = run(['--link', '--json', '-'], env, input)
  assert.equal(out.status, 0, out.stderr)
  const { link, variants, code } = JSON.parse(out.stdout)
  assert.equal(link.path, join(dir, link.path.split('/').at(-1)))
  assert.ok(link.url.startsWith('file:///'))
  assert.equal(decodeURIComponent(link.markdown.split('](')[1].slice(0, -1)), link.path)
  assert.ok(!link.markdown.includes('link ('))
  const markup = readFileSync(link.path, 'utf8')
  const block = markup.match(/<script type="application\/json" id="aden-chat">(.+?)<\/script>/)[1]
  const data = JSON.parse(block)
  assert.equal(data.code, code)
  assert.deepEqual(data.report.variants[0].characters[0].result.build, variants[0].members[0].build)
  assert.equal(run(['--link', input], env).stdout.split('\n')[0], link.markdown)
  const other = run(['--link', '--json', 'Пак, 2 лучники, БД, бішоп, варк, максимум DPS'], env)
  assert.equal(other.status, 0, other.stderr)
  const next = JSON.parse(other.stdout)
  assert.notEqual(next.link.path, link.path)
  assert.equal(readFileSync(link.path, 'utf8'), markup)
  assert.equal(run(['--link', 'ADEN1 {"command":"hello"}'], env).status, 1)
  const privateInput = 'hidden_private_note_001</script><script>throw 99</script>'
  const x = run(['--link', '--json', '-'], env, input + ' ' + privateInput)
  assert.equal(x.status, 0, x.stderr)
  assert.ok(!readFileSync(JSON.parse(x.stdout).link.path, 'utf8').includes('hidden_private_note_001'))
  writeFileSync(link.path, 'manual edits')
  assert.equal(run(['--link', input], env).status, 1)
  assert.equal(readFileSync(link.path, 'utf8'), 'manual edits')
})
