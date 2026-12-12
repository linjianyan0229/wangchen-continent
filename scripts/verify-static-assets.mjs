import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { readdir, readFile } from 'node:fs/promises'
import { extname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const base = process.env.STATIC_BASE_URL || process.env.SMOKE_BASE_URL
assert(base && /^https?:\/\//.test(base), 'Set STATIC_BASE_URL or SMOKE_BASE_URL to the deployment')
const publicDir = fileURLToPath(new URL('../web/public/', import.meta.url))
const mimeTypes = { '.mp4': 'video/mp4', '.webm': 'video/webm', '.png': 'image/png', '.webp': 'image/webp', '.jpg': 'image/jpeg', '.woff2': 'font/woff2' }
const sha256 = bytes => createHash('sha256').update(bytes).digest('hex')

async function files(directory, prefix = '') {
  const result = []
  for (const entry of await readdir(directory, { withFileTypes: true })) {
    const relative = prefix + entry.name
    if (entry.isDirectory()) result.push(...await files(join(directory, entry.name), relative + '/'))
    else {
      assert(entry.isFile(), `Unsupported public file: ${relative}`)
      result.push(relative)
    }
  }
  return result.sort()
}

async function get(path) {
  const response = await fetch(new URL(path, base), {
    headers: { 'Cache-Control': 'no-cache' },
    redirect: 'error',
    signal: AbortSignal.timeout(15000),
  })
  assert.equal(response.status, 200, `${path}: expected HTTP 200, received ${response.status}`)
  return response
}

const paths = await files(publicDir)
assert(paths.length > 0, 'No public files found')
for (const path of paths) {
  const urlPath = '/' + path.split('/').map(encodeURIComponent).join('/')
  const response = await get(urlPath)
  const expected = await readFile(resolve(publicDir, path))
  const actual = Buffer.from(await response.arrayBuffer())
  assert.equal(sha256(actual), sha256(expected), `${urlPath}: response content differs from source`)
  if (mimeTypes[extname(path)]) {
    assert.equal(response.headers.get('content-type')?.split(';')[0], mimeTypes[extname(path)], `${urlPath}: incorrect content type`)
  }
}

const index = await (await get('/login')).text()
const bundles = [...index.matchAll(/(?:src|href)="(\/assets\/[^"]+\.(?:js|css))"/g)].map(match => match[1])
assert(bundles.some(path => path.endsWith('.js')) && bundles.some(path => path.endsWith('.css')), 'Missing application bundles')
for (const path of bundles) {
  const response = await get(path)
  assert((await response.arrayBuffer()).byteLength > 0, `${path}: empty application bundle`)
}
console.log(`PASS: ${paths.length} public files match SHA256 and media types; SPA route and ${bundles.length} application bundles load.`)
