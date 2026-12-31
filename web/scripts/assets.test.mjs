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
const newMappings = [...expansion.matchAll(mappingRow)]
const mappings = [...baselineMappings, ...newMappings]
const expectedCdn = new Map(mappings.map(([, key, url]) => [key, url]))
const localScenes = ['九霄仙墟', '坊市长街', '洞府器房', '混沌仙墟', '灵泉洞府', '炼丹室', '赤炎古道', '赤炎龙墟']

function folderFor(source) {
  if (/\.(?:mp4|webm)$/.test(source)) return 'video'
  if (/\.webp$/.test(source)) return 'scenes'
  if (/^(?:actor_|avatar_|monster_|boss_|sect_boss_)/.test(source)) return 'actors'
  if (source.startsWith('npc_')) return 'npcs'
  if (source.startsWith('vfx_')) return 'vfx'
  if (source.startsWith('icon_')) return 'icons'
  assert.fail('Unclassified source filename ' + source)
}

test('exact CDN map and inverse cover 286 of the 305 real files', async () => {
  const assets = harness()
  assert.equal(rows.length, 287)
  assert.equal(baselineMappings.length, 268)
  assert.equal(newMappings.length, 18)
  assert.equal(expectedCdn.size, 286)
  assert.equal(new Set(expectedCdn.values()).size, 286)
  assert.equal(assets.CDN_TO_LOCAL_KEY.size, 286)
  assert.deepEqual({ ...assets.CDN_ASSETS }, Object.fromEntries(expectedCdn))
  const counts = {}, localOnly = [], expectedFiles = new Set()
  const allFiles = [
    ...rows.map(([, original, localized]) => ({ key: folderFor(original) + '/' + localized, alias: folderFor(original) + '/' + original })),
    ...newMappings.map(([, key]) => ({ key, alias: key })),
  ]
  for (const { key, alias } of allFiles) {
    const folder = key.split('/')[0]
    expectedFiles.add(key)
    const encoded = localPath(key)
    const cdn = expectedCdn.get(key)
    if (cdn) {
      counts[folder] = (counts[folder] ?? 0) + 1
      assert.match(cdn, /^https:\/\/1636471\.cdn\.123clouddisk\.com\/1636471\/[a-z\d]+==\.(png|webp)$/i)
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
  assert.equal(inventory.length, 305)
  assert.deepEqual(new Set(inventory), expectedFiles)
  assert.deepEqual(counts, { icons: 169, actors: 31, vfx: 64, npcs: 6, scenes: 16 })
  assert.deepEqual(localOnly.filter(key => key.startsWith('scenes/')).sort(), localScenes.map(name => 'scenes/' + name + '.webp').sort())
  assert.equal(localOnly.filter(key => key.startsWith('video/')).length, 11)
  assert.equal(localOnly.length, 19)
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
