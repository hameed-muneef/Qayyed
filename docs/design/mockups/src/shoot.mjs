import { chromium } from '/tmp/q/pw/node_modules/playwright-core/index.mjs'
const b = await chromium.launch({ executablePath: '/usr/bin/google-chrome', args: ['--no-sandbox','--allow-file-access-from-files'] })
const p = await b.newPage({ viewport: { width: 1700, height: 900 }, deviceScaleFactor: 1 })
p.on('pageerror', e => console.log('ERR', e))
await p.goto('file:///tmp/q/mock/mock.html'); await p.waitForTimeout(800); await p.evaluate(() => document.fonts.ready)
for (const id of ['s1','s2','s3','s4','s5','s6','s7','s8','ds']) await (await p.$('#' + id)).screenshot({ path: `/tmp/q/mock/${id}.png` })
await b.close()
