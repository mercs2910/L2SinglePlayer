// Serves only the calculator page, only to this computer. Chat apps drop
// "#build=" from links to files but keep it in http links.
import { createServer } from 'node:http'
import { existsSync, readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

export const port = Number(process.env.ADEN_DPS_PORT || 8798)
export const marker = 'x-aden-dps'
export const findPage = () =>
  [
    process.env.DPS_FILE,
    fileURLToPath(new URL('./dist/index.html', import.meta.url)),
    fileURLToPath(new URL('../../../Aden-DPS.html', import.meta.url)),
  ].find((file) => file && existsSync(file))

if (process.argv[1] === fileURLToPath(import.meta.url))
  createServer((req, res) => {
    res.setHeader(marker, process.pid)
    if (!['GET', 'HEAD'].includes(req.method) || req.url !== '/') return res.writeHead(404).end()
    try {
      // Read every time, so a rebuilt calculator appears without a restart.
      const html = readFileSync(findPage())
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store' })
      res.end(html)
    } catch {
      res.writeHead(500).end()
    }
  }).listen(port, '127.0.0.1')
