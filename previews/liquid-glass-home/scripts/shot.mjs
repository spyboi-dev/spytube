// HD screenshot helper: drives headless Chrome over CDP so the liquid-glass WebGL
// surfaces are captured at a real device scale (3x on phones, 2x on desktop).
//
//   node scripts/shot.mjs --width 390 --height 844 --scale 3 --url URL --out /downloads/shots/x.png \
//     [--step 'js-to-run||waitMs'] [--step ...]
import { spawn } from 'node:child_process'
import { writeFileSync } from 'node:fs'

const args = process.argv.slice(2)
const get = (name, fallback) => {
  const i = args.indexOf(`--${name}`)
  return i >= 0 ? args[i + 1] : fallback
}
const collect = (name) => args.reduce((acc, value, i) => (value === `--${name}` ? [...acc, args[i + 1]] : acc), [])

const width = Number(get('width', 390))
const height = Number(get('height', 844))
const scale = Number(get('scale', 3))
const mobile = get('mobile', 'true') === 'true'
const url = get('url')
const out = get('out')
const settle = Number(get('settle', 4500))
const steps = collect('step')
const flags = collect('flag')

const port = 9300 + Math.floor(Math.random() * 400)
const chrome = spawn(
  'google-chrome',
  [
    '--headless=new',
    '--no-sandbox',
    '--disable-dev-shm-usage',
    '--hide-scrollbars',
    '--disable-lcd-text',
    `--remote-debugging-port=${port}`,
    `--window-size=${width},${height}`,
    ...flags,
    'about:blank',
  ],
  { stdio: 'ignore' },
)

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

let targets
for (let attempt = 0; attempt < 80; attempt += 1) {
  try {
    const response = await fetch(`http://127.0.0.1:${port}/json/list`)
    targets = await response.json()
    if (targets.length) break
  } catch {
    // Chrome is still starting.
  }
  await sleep(150)
}
if (!targets?.length) throw new Error('chrome did not expose a debugging target')

const socket = new WebSocket(targets[0].webSocketDebuggerUrl)
await new Promise((resolve) => socket.addEventListener('open', resolve, { once: true }))

let nextId = 0
const pending = new Map()
socket.addEventListener('message', (event) => {
  const message = JSON.parse(event.data)
  if (message.id && pending.has(message.id)) {
    pending.get(message.id)(message)
    pending.delete(message.id)
  }
})

const send = (method, params = {}) =>
  new Promise((resolve, reject) => {
    const id = (nextId += 1)
    pending.set(id, (message) => (message.error ? reject(new Error(`${method}: ${message.error.message}`)) : resolve(message.result)))
    socket.send(JSON.stringify({ id, method, params }))
  })

try {
  await send('Page.enable')
  await send('Emulation.setDeviceMetricsOverride', {
    width,
    height,
    deviceScaleFactor: scale,
    mobile,
    screenWidth: width,
    screenHeight: height,
  })
  await send('Page.navigate', { url })
  await sleep(settle)

  for (const step of steps) {
    const [expression, wait] = step.split('||')
    const result = await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true })
    if (result.exceptionDetails) throw new Error(`step failed: ${result.exceptionDetails.text}`)
    if (result.result?.value !== undefined) console.log('step:', JSON.stringify(result.result.value))
    await sleep(Number(wait || 1200))
  }

  const report = get('report')
  if (report) {
    const result = await send('Runtime.evaluate', { expression: report, awaitPromise: true, returnByValue: true })
    console.log('report:', JSON.stringify(result.result?.value ?? result.exceptionDetails?.text ?? null))
  }

  const shot = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false })
  writeFileSync(out, Buffer.from(shot.data, 'base64'))
  console.log(`saved ${out} (${width}x${height} @${scale}x)`)
} finally {
  socket.close()
  chrome.kill()
}
