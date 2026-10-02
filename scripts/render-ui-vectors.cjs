const { chromium } = require('playwright')
const fs = require('node:fs')
;(async () => {
  const jobs = JSON.parse(fs.readFileSync(0, 'utf8'))
  const browser = await chromium.launch({ headless: true, channel: process.env.UI_BROWSER_CHANNEL || 'msedge' })
  try {
    const page = await browser.newPage({ deviceScaleFactor: 1 })
    for (const job of jobs) {
      await page.setViewportSize({ width: job.width, height: job.height })
      await page.setContent('<style>html,body{margin:0;background:transparent}svg{display:block;width:100vw;height:100vh}</style>' + job.svg)
      await page.screenshot({ path: job.path, omitBackground: true })
    }
  } finally { await browser.close() }
})().catch(error => { console.error(error); process.exitCode = 1 })
