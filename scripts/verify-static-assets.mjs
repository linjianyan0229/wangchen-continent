import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { readdir, readFile } from 'node:fs/promises'
import { extname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const base = process.env.STATIC_BASE_URL || process.env.SMOKE_BASE_URL
assert(base && /^https?:\/\//.test(base), 'Set STATIC_BASE_URL or SMOKE_BASE_URL to the local preview')
const publicDir = fileURLToPath(new URL('../web/public/', import.meta.url))
const guide = await readFile(new URL('../docs/ASSET_RENAME_GUIDE.md', import.meta.url), 'utf8')
const expansion = await readFile(new URL('../docs/V100_REALM_DUNGEON_EXPANSION_PLAN.md', import.meta.url), 'utf8')
const mimeTypes = {
  '.mp4': 'video/mp4', '.webm': 'video/webm', '.png': 'image/png',
  '.webp': 'image/webp', '.jpg': 'image/jpeg', '.svg': 'image/svg+xml', '.woff2': 'font/woff2',
}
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

function folderFor(source) {
  if (/\.(?:mp4|webm)$/.test(source)) return 'video'
  if (/\.webp$/.test(source)) return 'scenes'
  if (/^(?:actor_|avatar_|monster_|boss_|sect_boss_)/.test(source)) return 'actors'
  if (source.startsWith('npc_')) return 'npcs'
  if (source.startsWith('vfx_')) return 'vfx'
  if (source.startsWith('icon_')) return 'icons'
  assert.fail(`Unclassified asset filename in rename guide: ${source}`)
}

const expected = new Set([...guide.matchAll(/^\| `([^`]+)` \| `([^`]+)` \|/gm)]
  .map(([, oldName, newName]) => `assets/${folderFor(oldName)}/${newName}`))
assert.equal(expected.size, 287, 'Rename guide must define all 287 runtime files uniquely')
const additions = [...expansion.matchAll(/^\| `([^`]+)` \| `https:\/\/[^`]+` \|/gm)]
assert.equal(additions.length, 18, 'Expected 18 new v1.0 assets')
for (const [, key] of additions) expected.add('assets/' + key)
assert.equal(expected.size, 305, 'Expansion assets must be unique and distinct from renamed files')
// UI batches also replace existing artwork. Only new local paths grow the inventory.
for (const [guideName, count] of [
  ['V200_UI_REFACTOR_EXECUTION_GUIDE.md', 38],
  ['V201_BATCH_A_ASSETS_AND_UI_POLISH.md', 51],
  ['V210_CONTENT_EXPANSION_EXECUTION_GUIDE.md', 157],
]) {
  const document = await readFile(new URL('../docs/' + guideName, import.meta.url), 'utf8')
  const paths = [...document.matchAll(/^\| `([^`]+)` \| `https:\/\/[^`]+` \|/gm)].map(match => match[1])
  assert.equal(paths.length, count, guideName)
  assert.equal(new Set(paths).size, count, guideName + ': duplicate asset path')
  for (const path of paths) expected.add('assets/' + path)
}
assert.equal(expected.size, 491, 'Expected the complete v2.1.0 inventory')
const categoryCounts = new Map()
for (const path of expected) {
  const folder = path.split('/')[1]
  categoryCounts.set(folder, (categoryCounts.get(folder) ?? 0) + 1)
}
assert.deepEqual(Object.fromEntries([...categoryCounts].sort()), {
  actors: 47, icons: 318, npcs: 6, scenes: 45, vfx: 64, video: 11,
})

const paths = await files(publicDir)
const runtimeAssets = new Set(paths.filter(path => path.startsWith('assets/')))
assert.deepEqual(runtimeAssets, expected, 'Runtime files must exactly match the guide and expansion inventories')
for (const path of expected) {
  const source = await readFile(resolve(publicDir, path))
  assert(source.length > 0, `${path}: empty asset`)
  if (path.startsWith('assets/video/') && /(?:天劫落雷特效|破境飞升特效)\.(?:webm|mp4)$/.test(path)) {
    assert(source.length <= 1000000, `${path}: exceeds its published size limit`)
  }
}

for (const path of paths) {
  const urlPath = '/' + path.split('/').map(encodeURIComponent).join('/')
  const response = await get(urlPath)
  const expectedBytes = await readFile(resolve(publicDir, path))
  const actualBytes = Buffer.from(await response.arrayBuffer())
  assert.equal(sha256(actualBytes), sha256(expectedBytes), `${urlPath}: response content differs from source`)
  if (mimeTypes[extname(path)]) {
    assert.equal(response.headers.get('content-type')?.split(';')[0], mimeTypes[extname(path)],
      `${urlPath}: incorrect content type`)
  }
}

const index = await (await get('/login')).text()
const bundles = [...index.matchAll(/(?:src|href)="(\/assets\/[^"]+\.(?:js|css))"/g)].map(match => match[1])
assert(bundles.some(path => path.endsWith('.js')) && bundles.some(path => path.endsWith('.css')),
  'Missing application bundles')
for (const path of bundles) {
  const response = await get(path)
  assert((await response.arrayBuffer()).byteLength > 0, `${path}: empty application bundle`)
}
console.log(`PASS: ${runtimeAssets.size} localized assets and ${paths.length} public files match SHA256/MIME; SPA route and ${bundles.length} app bundles load.`)
