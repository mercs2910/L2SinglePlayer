import { accessSync, copyFileSync, renameSync, symlinkSync, readFileSync, rmSync } from 'node:fs'
import { resolve, relative } from 'node:path'
const target = resolve('../../server/game/data/aibots/map')
const calculator = resolve('../dps/dist/index.html')
for (const name of ['rank', 'ai', 'index', 'settings', 'quests', 'crystals'])
  accessSync(target + '/' + name + '.html')
accessSync(calculator)
accessSync('dist/aden.html')
// The DPS builder replaces its output atomically. A relative link follows both new
// releases and moves of the whole installation, without a second HTTP server.
const stage = target + '/.aden-install-' + process.pid
try {
  symlinkSync(relative(target, calculator), stage)
  if (!readFileSync(stage).equals(readFileSync(calculator))) throw Error('Не вдалося перевірити калькулятор')
  renameSync(stage, target + '/aden-dps.html')
  copyFileSync('dist/aden.html', stage)
  renameSync(stage, target + '/aden.html')
  console.log('Панель встановлена у ' + target)
} finally {
  rmSync(stage, { force: true })
}
