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
// Pin the expansion inventory: a missing file must fail before the HTTP loop.
const expansionIcons = [
  'elixir_hp_medium','elixir_mp_medium','elixir_thunder_ward','elixir_yuanying','elixir_huashen','elixir_dujie',
  'mat_thunder_wood','mat_star_sand','equip_frost_armor','equip_thunder_spear','equip_tribulation_jade',
  'equip_nine_nether_seal','equip_chaos_lotus_lamp','equip_nine_heavens_sword','item_lightning_talisman',
  'item_substitute_doll','cult_purple_star','cult_chaos_sutra','skill_frost_prison','skill_fire_lotus',
  'skill_star_aegis','key_thunder_palace','key_dragon_ruin','key_chaos_gate','mat_dragon_marrow',
  'recycle_furnace','tribulation_cloud','escape_ward',
]
const expansion = [
  ...expansionIcons.map(name => 'assets/icons/icon_' + name + '.png'),
  ...['thunder_leopard','flame_wyrm','void_sword_spirit'].map(name => 'assets/actors/monster_' + name + '.png'),
  ...['thunder-abyss','void-star-sea'].map(name => 'assets/scenes/scene-' + name + '.webp'),
  ...['elixir_perm_hp','elixir_perm_mp','elixir_perm_atk','elixir_perm_def','elixir_perm_spd','elixir_battle_def','elixir_battle_spd','elixir_battle_berserk'].map(name => 'assets/icons/icon_' + name + '.png'),
  ...['frost_prison_cast','frost_prison_release','frost_prison_impact','frost_prison_end','fire_lotus_cast','fire_lotus_release','fire_lotus_impact','fire_lotus_end','star_aegis_cast','star_aegis_release','star_aegis_impact','star_aegis_end','leopard_thunder_dash','wyrm_flame_breath','sword_spirit_rain','monster_star_shield','elixir_great_heal','elixir_great_mana','elixir_stat_burst','elixir_iron_ward'].map(name => 'assets/vfx/vfx_' + name + '.png'),
  ...['herbalist_lin','sword_vagrant','bamboo_maiden','market_merchant','fire_forger','star_astrologer'].map(name => 'assets/npcs/npc_' + name + '.png'),
]
assert.equal(expansion.length, 67)
const raidAssets = [
  ...['secret-thunder-palace', 'secret-dragon-ruin', 'secret-chaos-gate', 'nine-heavens-ruin'].map(name => 'assets/scenes/scene-' + name + '.webp'),
  ...['boss_sword_sovereign', 'boss_thunder_emperor', 'boss_ancient_flame_dragon', 'boss_chaos_demon_lord',
    'monster_celestial_puppet', 'monster_void_phoenix'].map(name => 'assets/actors/' + name + '.png'),
  ...['equip_sword_sovereign_blade', 'equip_thunder_crown', 'equip_dragon_scale_robe', 'equip_chaos_bell',
    'equip_celestial_ring', 'equip_phoenix_cloak', 'mat_chaos_crystal', 'elixir_revive_dew', 'skill_lotus_rain',
    'skill_xuanwu_array', 'cult_nine_heavens', 'book_lotus_rain', 'book_xuanwu_array', 'book_nine_heavens',
    'team_banner', 'boss_skull'].map(name => 'assets/icons/icon_' + name + '.png'),
  ...['lotus_rain_team', 'xuanwu_array_team', 'revive_pillar', 'boss_warning_sigil', 'boss_ten_thousand_swords',
    'boss_purple_tribulation', 'boss_dragon_inferno', 'boss_chaos_annihilation'].map(name => 'assets/vfx/vfx_' + name + '.png'),
  'assets/video/fx-boss-encounter.mp4',
]
assert.equal(raidAssets.length, 35)
for (const path of raidAssets) assert(paths.includes(path), 'Missing raid asset: ' + path)
for (const path of expansion) assert(paths.includes(path), 'Missing expansion asset: ' + path)
for (const ext of ['mp4', 'webm']) {
  const path = 'assets/video/fx-tribulation-lightning.' + ext
  assert(paths.includes(path), 'Missing lightning video: ' + path)
  const bytes = await readFile(resolve(publicDir, path))
  assert(bytes.length > 0 && bytes.length <= 1000000, 'Lightning video exceeds 1 MB: ' + path)
}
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
