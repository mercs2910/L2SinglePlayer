import { mkdirSync, mkdtempSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { execFileSync } from 'node:child_process'

mkdirSync('dist', { recursive: true })
const temp = mkdtempSync('dist/build-')
try {
  const file = temp + '/index.html'
  execFileSync(
    'astryx',
    [
      'experimental',
      'export',
      'src/pages/dashboard.tsx',
      '--out',
      file,
      '--title',
      'Echoes of Aden · Калькулятор DPS',
    ],
    { stdio: 'inherit' },
  )
  // The editor payload includes a second copy of all sources, data and
  // icons. Keep the offline runtime self-contained and below doctor's 5 MB
  // scan limit. The original editable project lives in src/.
  const html = readFileSync(file, 'utf8')
    .replace('<html lang="en"', '<html lang="uk"')
    .replace(/<script type="application\/x-astryx-source">[\s\S]*?<\/script>/, '')
  writeFileSync(file, html)
  renameSync(file, 'dist/index.html')
} finally {
  rmSync(temp, { recursive: true })
}
