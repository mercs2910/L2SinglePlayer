import { mkdirSync, mkdtempSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
import { planMarker } from './link.mjs'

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
  const html = readFileSync(file, 'utf8')
  writeFileSync(
    file,
    html.replace('<html lang="en"', '<html lang="uk"').replace('</head>', planMarker + '</head>'),
  )
  renameSync(file, 'dist/index.html')
} finally {
  rmSync(temp, { recursive: true })
}
