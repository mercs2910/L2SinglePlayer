import { mkdirSync, mkdtempSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
mkdirSync('dist', { recursive: true })
const temp = mkdtempSync('dist/build-')
try {
  const file = temp + '/aden.html'
  execFileSync(
    'astryx',
    [
      'experimental',
      'export',
      'src/pages/dashboard.tsx',
      '--out',
      file,
      '--title',
      'Літопис Адена · Echoes of Aden',
    ],
    { stdio: 'inherit' },
  )
  const html = readFileSync(file, 'utf8')
    .replace('<html lang="en"', '<html lang="uk"')
    .replace(/<script type="application\/x-astryx-source">[\s\S]*?<\/script>/, '')
  writeFileSync(file, html)
  renameSync(file, 'dist/aden.html')
} finally {
  rmSync(temp, { recursive: true, force: true })
}
