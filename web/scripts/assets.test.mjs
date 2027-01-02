import assert from 'node:assert/strict'
import { readFile, readdir } from 'node:fs/promises'
import { harness, localPath } from './asset-harness.mjs'
import { test } from 'node:test'
import * as vue from 'vue'

const root = new URL('../public/assets/', import.meta.url)
const renameGuide = await readFile(new URL('../../docs/ASSET_RENAME_GUIDE.md', import.meta.url), 'utf8')
const cdnGuide = await readFile(new URL('../../docs/CDN_FALLBACK_GUIDE.md', import.meta.url), 'utf8')
const expansion = await readFile(new URL('../../docs/V100_REALM_DUNGEON_EXPANSION_PLAN.md', import.meta.url), 'utf8')
const rows = [...renameGuide.matchAll(/^\| \x60([^\x60]+)\x60 \| \x60([^\x60]+)\x60 \|/gm)]
const mappingRow = /^\| \x60([^\x60]+)\x60 \| \x60(https:\/\/[^\x60]+)\x60 \|/gm
const baselineMappings = [...cdnGuide.matchAll(mappingRow)]
const v100Mappings = [...expansion.matchAll(mappingRow)]
const v200Guide = await readFile(new URL('../../docs/V200_UI_REFACTOR_EXECUTION_GUIDE.md', import.meta.url), 'utf8')
const v200Mappings = [...v200Guide.matchAll(mappingRow)]
const v201Guide = await readFile(new URL('../../docs/V201_BATCH_A_ASSETS_AND_UI_POLISH.md', import.meta.url), 'utf8')
const v201Mappings = [...v201Guide.matchAll(mappingRow)]
const v210Guide = await readFile(new URL('../../docs/V210_CONTENT_EXPANSION_EXECUTION_GUIDE.md', import.meta.url), 'utf8')
const v210Mappings = [...v210Guide.matchAll(mappingRow)]
const mappings = [...baselineMappings, ...v100Mappings, ...v200Mappings, ...v201Mappings, ...v210Mappings]
const expectedCdn = new Map(mappings.map(([, key, url]) => [key, url]))
const localScenes = []

function folderFor(source) {
  if (/\.(?:mp4|webm)$/.test(source)) return 'video'
  if (/\.webp$/.test(source)) return 'scenes'
  if (/^(?:actor_|avatar_|monster_|boss_|sect_boss_)/.test(source)) return 'actors'
  if (source.startsWith('npc_')) return 'npcs'
  if (source.startsWith('vfx_')) return 'vfx'
  if (source.startsWith('icon_')) return 'icons'
  assert.fail('Unclassified source filename ' + source)
}

test('battle focus uses visible portrait bounds regardless of alias, encoding or CDN availability', () => {
  const a = harness()
  for (const [key, center] of [['赤眼妖狼', .60], ['雷纹玄豹', .63], ['噬脉玄虎', .55], ['青衫剑修', .5], ['青苔石傀', .5]]) {
    const path = 'actors/' + key + '.png'
    assert.equal(a.actorCenterY(path), center)
    assert.equal(a.actorCenterY(a.localAssetUrl(path)), center)
    a.resolveAssetFallback(a.assetUrl(path))
    assert.equal(a.actorCenterY(key + '.png'), center)
  }
  assert.equal(a.actorCenterY('monster_demon_wolf.png'), .60)
  assert.equal(a.actorCenterY('unknown.png'), .5)
})

test('exact CDN map and inverse cover 480 of the 491 real files', async () => {
  const assets = harness()
  assert.equal(rows.length, 287)
  assert.equal(baselineMappings.length, 268)
  assert.equal(v100Mappings.length, 18)
  assert.equal(v200Mappings.length, 38)
  assert.equal(v201Mappings.length, 51)
  assert.equal(new Set(v201Mappings.map(([, key]) => key)).size, 51)
  assert.equal(new Set(v201Mappings.map(([, , url]) => url)).size, 51)
  assert.equal(v210Mappings.length, 157)
  assert.equal(new Set(v210Mappings.map(([, key]) => key)).size, 157)
  assert.equal(expectedCdn.size, 480)
  assert.equal(new Set(expectedCdn.values()).size, 480)
  assert.equal(assets.CDN_TO_LOCAL_KEY.size, 480)
  assert.deepEqual({ ...assets.CDN_ASSETS }, Object.fromEntries(expectedCdn))
  const counts = {}, localOnly = [], expectedFiles = new Set()
  const allFiles = [
    ...rows.map(([, original, localized]) => ({ key: folderFor(original) + '/' + localized, alias: folderFor(original) + '/' + original })),
    ...[...v100Mappings, ...v200Mappings, ...v201Mappings, ...v210Mappings].map(([, key]) => ({ key, alias: key })),
  ]
  for (const { key, alias } of allFiles) {
    const folder = key.split('/')[0]
    if (expectedFiles.has(key)) continue
    expectedFiles.add(key)
    const encoded = localPath(key)
    const cdn = expectedCdn.get(key)
    if (cdn) {
      counts[folder] = (counts[folder] ?? 0) + 1
      assert.match(cdn, /^https:\/\/1636471\.cdn\.123clouddisk\.com\/1636471\/[a-z\d]+==\.(png|webp|svg)$/i)
      assert.equal(assets.CDN_TO_LOCAL_KEY.get(cdn), key)
      assert.ok(cdn.endsWith(key.slice(key.lastIndexOf('.'))), key)
    } else localOnly.push(key)
    for (const input of ['assets/' + key, '/' + alias, encoded]) {
      assert.equal(assets.localAssetUrl(input), encoded, input)
      assert.equal(assets.cdnAssetUrl(input), cdn, input)
      assert.equal(assets.assetUrl(input), cdn ?? encoded, input)
    }
  }
  const inventory = (await readdir(root, { recursive: true, withFileTypes: true }))
    .filter(entry => entry.isFile()).map(entry => entry.parentPath.split(/[\\/]/).at(-1) + '/' + entry.name)
  assert.equal(inventory.length, 491)
  assert.deepEqual(new Set(inventory), expectedFiles)
  assert.deepEqual(counts, { icons: 318, actors: 47, vfx: 64, npcs: 6, scenes: 45 })
  assert.deepEqual(localOnly.filter(key => key.startsWith('scenes/')).sort(), localScenes.map(name => 'scenes/' + name + '.webp').sort())
  assert.equal(localOnly.filter(key => key.startsWith('video/')).length, 11)
  assert.equal(localOnly.length, 11)
})

test('all 22 v2.0.1 monster and boss fallbacks are 512px square PNGs', async () => {
  const actors = v201Mappings.filter(([, key]) => key.startsWith('actors/'))
  assert.equal(actors.length, 22)
  for (const [, key] of actors) {
    const file = await readFile(new URL(key, root))
    assert.equal(file.subarray(0, 8).toString('hex'), '89504e470d0a1a0a', key)
    assert.deepEqual([file.readUInt32BE(16), file.readUInt32BE(20)], [512, 512], key)
  }
})

test('v2.1.0 icons and actors keep their full resolution', async () => {
  for (const [, key] of v210Mappings) {
    if (!key.endsWith('.png')) continue
    const file = await readFile(new URL(key, root))
    const side = key.startsWith('icons/') ? 128 : 512
    assert.deepEqual([file.readUInt32BE(16), file.readUInt32BE(20)], [side, side], key)
  }
})

test('each v2.0.1 and v2.1.0 image falls back to its own local file', () => {
  const assets = harness()
  const stop = assets.installAssetFallback()
  // Mount the whole batch before failures trip the consecutive-error circuit breaker.
  const pending = [...v201Mappings, ...v210Mappings].map(([, key]) => [key, assets.image(assets.assetUrl(key))])
  for (const [key, image] of pending) {
    assert.equal(assets.signal('error', image), true, key)
    assert.equal(image.src, assets.local(key), key)
    assert.equal(assets.signal('error', image), false, key)
  }
  stop()
})

test('desktop scenes default to stills and respect saved video and motion settings', () => {
  for (const [saved, enabled] of [[{}, false], [{ dynamicVideo: true }, true],
    [{ dynamicVideo: false }, false], [{ dynamicVideo: true, reduceMotion: true }, false]]) {
    const prefs = harness('', saved).load('composables/usePreferences')
    const scope = vue.effectScope()
    scope.run(() => prefs.initializePreferences())
    assert.equal(prefs.usePreferences().dynamicVideo, saved.dynamicVideo ?? false)
    assert.equal(prefs.sceneVideoEnabled.value, enabled)
    scope.stop()
  }
})

test('helper paths preserve aliases, explicit base URLs and safe encoding', () => {
  const assets = harness()
  assert.equal(assets.actorPortraitPath('actor_cultivator_cyan'), expectedCdn.get('actors/青衫剑修.png'))
  assert.equal(assets.actorAvatarPath('actor_cultivator_white'), expectedCdn.get('actors/白衣剑修_头像.png'))
  assert.equal(assets.actorMeditatePath('actor_cultivator_elder'), expectedCdn.get('actors/墨袍道长_打坐.png'))
  assert.equal(assets.sectBossPortraitPath('sect_boss_nether_ape'), expectedCdn.get('actors/九幽镇岳魔猿.png'))
  assert.equal(assets.vfxAsset('vfx_basic_slash'), expectedCdn.get('vfx/特效_普攻挥砍.png'))
  assert.equal(assets.videoAsset('fx-breakthrough-ascend', 'mp4'), localPath('video/破境飞升特效.mp4'))
  const key = 'icons/储物袋.png'
  const custom = harness(' https://cdn.example.test/game-assets/ ')
  assert.equal(custom.assetUrl('icons/icon_storage_bag.png'), 'https://cdn.example.test/game-assets/' + localPath(key).slice(8))
  assert.equal(custom.localAssetUrl(key), localPath(key))
  assert.equal(custom.cdnAssetUrl(key), expectedCdn.get(key))
  assert.equal(custom.resolveAssetFallback(custom.assetUrl(key)), undefined)
  for (const invalid of ['icons/../secret', 'icons/%2e%2E/secret', 'icons/.%2e/secret', 'icons/%2e/secret',
    'icons/foo%2f..%2fsecret', 'icons/..\\secret', 'icons/%5Csecret', 'icons/%252e%252e/secret',
    '//example.test/x.png', 'https://example.test/x.png', 'icons/%ZZ.png']) {
    assert.equal(assets.localAssetUrl(invalid), '/assets/', invalid)
    assert.equal(assets.cdnAssetUrl(invalid), undefined, invalid)
    assert.equal(custom.assetUrl(invalid), '/assets/', invalid)
  }
})

test('unique CDN failures are cached and five in a row route subsequent images locally', () => {
  const assets = harness()
  const [first, second, third, fourth, fifth, sixth, seventh, eighth, ninth, tenth] = [...expectedCdn.keys()]
  const fail = key => assert.equal(assets.resolveAssetFallback(expectedCdn.get(key)), localPath(key))
  fail(first); fail(first); fail(second); fail(third); fail(fourth)
  assert.equal(assets.assetUrl(first), localPath(first))
  assert.equal(assets.assetUrl(fifth), expectedCdn.get(fifth))
  assets.recordCdnLoad(expectedCdn.get(fifth))
  for (const key of [fifth, sixth, seventh, eighth]) fail(key)
  assert.equal(assets.assetUrl(ninth), expectedCdn.get(ninth))
  fail(ninth)
  assert.equal(assets.assetUrl(tenth), localPath(tenth))
  assert.equal(assets.resolveAssetFallback(localPath(first)), undefined)
  assert.equal(assets.resolveAssetFallback('https://unrelated.test/icon.png'), undefined)
})

test('capture handles each new CDN source once, then lets component handlers see local errors', () => {
  const assets = harness()
  const stop = assets.installAssetFallback()
  const first = 'actors/青衫剑修_打坐.png', second = 'actors/青衫剑修.png'
  const image = assets.image(assets.assetUrl(first))
  assert.equal(assets.signal('error', image), true)
  assert.equal(image.src, assets.local(first))
  assert.equal(image.dataset.cdnFallbackFrom, expectedCdn.get(first))
  assert.equal(assets.signal('error', image), false)
  image.src = expectedCdn.get(first)
  assert.equal(assets.signal('error', image), false)
  image.src = assets.assetUrl(second)
  assets.changed(image)
  assert.equal(assets.signal('error', image), true)
  assert.equal(image.src, assets.local(second))
  assert.equal(assets.signal('error', { src: expectedCdn.get(second) }), false)
  stop()
})

test('a stalled image times out, while lazy images wait for the viewport and changed sources get their own deadline', () => {
  const assets = harness(), [first, second, third] = [...expectedCdn.keys()]
  const stop = assets.installAssetFallback()
  const image = assets.image(assets.assetUrl(first))
  const lazy = assets.image(assets.assetUrl(third), 'lazy')
  assets.advance(4500)
  image.src = assets.assetUrl(second)
  assets.changed(image)
  assets.advance(1000)
  assert.equal(image.src, expectedCdn.get(second))
  assert.equal(lazy.src, expectedCdn.get(third))
  assets.advance(4000)
  assert.equal(image.src, assets.local(second))
  assert.equal(assets.assetUrl(first), expectedCdn.get(first))
  assets.inView(lazy)
  assets.advance(5000)
  assert.equal(lazy.src, assets.local(third))
  stop()
})

test('preloads share image probes and warm the local fallback on error or timeout', async () => {
  const assets = harness(), [first, second, third] = [...expectedCdn.keys()]
  const a = assets.preloadAsset(assets.assetUrl(first)), b = assets.preloadAsset(assets.assetUrl(first))
  assert.equal(assets.probes.length, 1)
  assets.probes[0].onerror()
  assert.deepEqual(await Promise.all([a, b]), [localPath(first), localPath(first)])
  assert.deepEqual(assets.probes.map(image => image.src), [expectedCdn.get(first), assets.local(first)])
  const stalled = assets.preloadAsset(assets.assetUrl(second))
  assets.advance(5000)
  assert.equal(await stalled, localPath(second))
  assert.equal(assets.probes[2].src, '')
  assert.equal(assets.probes[3].src, assets.local(second))
  const healthy = assets.preloadAsset(assets.assetUrl(third))
  assets.probes[4].onload()
  assert.equal(await healthy, expectedCdn.get(third))
  assert.equal(await assets.preloadAsset(assets.assetUrl(third)), expectedCdn.get(third))
  assert.equal(assets.probes.length, 5)
})

test('backgrounds and posters share probes, disregard stale failures, and switch to local', async () => {
  const assets = harness()
  const first = 'scenes/锁妖塔.webp', second = 'scenes/宗门大殿.webp'
  const key = vue.ref(first)
  const scope = vue.effectScope()
  const [background, poster] = scope.run(() => [
    assets.useSceneBackground(() => assets.assetUrl(key.value)),
    assets.useSceneBackground(assets.assetUrl(second)),
  ])
  assert.equal(background.value, expectedCdn.get(first))
  assert.equal(poster.value, expectedCdn.get(second))
  key.value = second
  await vue.nextTick()
  assert.equal(assets.probes.length, 2)
  assets.probes[0].onerror()
  await new Promise(setImmediate)
  assert.equal(background.value, expectedCdn.get(second))
  assets.probes[1].onerror()
  await new Promise(setImmediate)
  assert.equal(background.value, localPath(second))
  assert.equal(poster.value, localPath(second))
  scope.stop()
})

test('the previous idle cover stays visible through CDN failure, local decode and out-of-order switches', async () => {
  const a = harness(), scope = vue.effectScope()
  const home = 'scenes/灵泉洞府.webp', frost = 'scenes/寒渊镜谷.webp', last = 'scenes/鸿蒙初境.webp'
  const key = vue.ref(home)
  const background = scope.run(() => a.useSceneBackground(() => a.assetUrl(key.value), { keepPrevious: true }))
  a.probes[0].onload()
  await new Promise(setImmediate)
  key.value = frost
  await vue.nextTick()
  a.probes[1].onerror()
  await new Promise(setImmediate)
  assert.equal(background.value, expectedCdn.get(home))
  a.probes[2].onload()
  await new Promise(setImmediate)
  assert.equal(background.value, localPath(frost))
  key.value = 'scenes/幽雾竹林.webp'
  await vue.nextTick()
  key.value = last
  await vue.nextTick()
  a.probes[4].onload()
  await new Promise(setImmediate)
  a.probes[3].onload()
  await new Promise(setImmediate)
  assert.equal(background.value, expectedCdn.get(last))
  scope.stop()
})
