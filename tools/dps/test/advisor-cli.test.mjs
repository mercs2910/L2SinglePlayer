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
