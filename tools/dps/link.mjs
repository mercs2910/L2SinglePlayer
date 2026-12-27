// A link carries only the validated request. The page computes the build itself,
// so the player's words never travel and no file is created per build.
import { spawn } from 'node:child_process'
import { setTimeout as sleep } from 'node:timers/promises'
import { fileURLToPath } from 'node:url'
import { findPage, marker, port } from './server.mjs'

const home = 'http://127.0.0.1:' + port + '/'

async function running() {
  let res
  try {
    res = await fetch(home, { method: 'HEAD', signal: AbortSignal.timeout(1000) })
  } catch (error) {
    if (error.cause?.code === 'ECONNREFUSED') return false
    throw new Error('Порт ' + port + ' не відповідає. Вкажи інший через ADEN_DPS_PORT.')
  }
  if (!res.headers.has(marker))
    throw new Error('Порт ' + port + ' зайнятий іншою програмою. Вкажи інший через ADEN_DPS_PORT.')
  return true
}

export async function makeLink(code, party) {
  if (!findPage()) throw new Error('Не знайдено збірку Aden DPS. Виконай npm run build у tools/dps.')
  if (!(await running())) {
    spawn(process.execPath, [fileURLToPath(new URL('./server.mjs', import.meta.url))], {
      detached: true,
      stdio: 'ignore',
    }).unref()
    let tries = 30
    while (!(await running())) {
      if (!tries--) throw new Error('Не вдалося запустити локальну сторінку Aden DPS.')
      await sleep(100)
    }
  }
  const url = home + '#build=' + encodeURIComponent(code)
  return {
    url,
    markdown: '[Відкрити ' + (party ? 'пачку' : 'білд') + ' в Aden DPS](' + url + ')',
  }
}
