import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { readFile } from 'node:fs/promises'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { test } from 'node:test'
import { runInNewContext } from 'node:vm'
import { compileScript, parse } from '@vue/compiler-sfc'
import postcss from 'postcss'
import ts from 'typescript'
import * as vue from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { smokeChoice, starterResources } from '../../scripts/smoke-fixtures.mjs'

const gameData = name => JSON.parse(readFileSync(new URL(`../../server/src/main/resources/game-data/${name}.json`, import.meta.url), 'utf8'))

test('deployment smoke skips paid merchant offers and preserves the pending event code', () => {
  const paid = { code: 'buy_secret_box', costStones: 25 }
  const free = { code: 'ask_market', costStones: 0 }
  const event = { eventCode: 'pending', code: 'merchant', choices: [paid, free] }
  assert.deepEqual(smokeChoice(event), { eventCode: 'pending', choiceCode: free.code })
  assert.throws(() => smokeChoice({ ...event, choices: [paid] }), /No free choice.*pending/)
})

test('deployment smoke can resolve every starter choice without spending stones', () => {
  const events = gameData('events').filter(event => event.regionCode === 'wild_bluestone' && event.type === 'CHOICE')
  assert.ok(events.some(event => event.code === 'v026_merchant_wilderness'))
  for (const event of events) {
    const { eventCode, choiceCode } = smokeChoice(event)
    assert.equal(eventCode, event.code)
    const selected = event.choices.find(choice => choice.code === choiceCode)
    assert.ok(selected, event.code)
    assert.equal(selected.costStones ?? 0, 0, event.code)
  }
})

test('deployment smoke can reach realm 3 independently of random stone drops', () => {
  const cost = gameData('realms').filter(realm => realm.order < 3)
    .reduce((sum, realm) => sum + realm.breakthroughStones, 0)
  assert.ok((starterResources.spiritStones ?? 0) >= cost)
})

// Exercise the panels' real setup functions with a reactive player and stubbed transport.
const srcDir = fileURLToPath(new URL('../src/', import.meta.url))
const epoch = Date.parse('2026-12-10T12:00:00Z')

async function mount(t, filename, api, player, log = () => {}, props = {}, bundle = {}, route = {}) {
  const path = resolve(srcDir, 'components', filename)
  const source = await readFile(path, 'utf8')
  const script = compileScript(parse(source, { filename }).descriptor, { id: 'progression-test' })
  const imports = {
    vue, 'vue-router': { useRouter: () => ({ push: async () => {} }), useRoute: () => route },
    '../api': { api, ApiError: class extends Error {} },
    '../stores/game': {
      useGameDataStore: () => ({ bundle: { realms: [], items: [], regions: [], ...bundle } }),
      usePlayerStore: () => player, useExploreStore: () => ({ log, logs: [] }),
    },
    '../composables/useActiveBattle': { useActiveBattle: () => ({ inActiveBattle: vue.ref(false) }) },
    '../composables/usePreferences': { sceneVideoEnabled: vue.ref(false), usePreferences: () => ({}) },
    '../services/authSession': { readToken: () => null },
    '../services/playerDeath': { hasPlayerDied: () => false, playerDeath: vue.ref(null) },
    '../services/gameSocket': {},
    '../utils/assets': { assetUrl: key => key, vfxAsset: key => key },
    '../utils/assetFallback': { preloadAsset: async () => {} },
    './social/panel': { usePanel: load => ({ refresh: load, loading: vue.ref(false), busy: vue.ref(false),
      error: vue.ref(''), notice: vue.ref(''), now: vue.ref(epoch) }) },
  }
  const cache = new Map()
  function compile(path, code = readFileSync(path, 'utf8')) {
    if (cache.has(path)) return cache.get(path)
    const { outputText } = ts.transpileModule(code, {
      compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
    })
    const exports = {}
    cache.set(path, exports)
    const require = id => {
      if (id in imports) return imports[id]
      if (id.endsWith('.vue') || id.endsWith('.css')) return {}
      return compile(resolve(dirname(path), id + '.ts'))
    }
    runInNewContext(outputText, { exports, require, setInterval, clearInterval, clearTimeout, setTimeout, Error, URLSearchParams }, { filename: path })
    return exports
  }
  const renderer = vue.createRenderer({
    createComment: () => ({}),
    insert(node, parent) { node.parent = parent },
    remove(node) { node.parent = null },
    parentNode: node => node.parent,
    nextSibling: () => null,
  })
  const component = { ...compile(path, script.content).default, render: () => null }
  const app = renderer.createApp({ render: () => vue.h(component, props) })
  app.mount({})
  t.after(() => app.unmount())
  await new Promise(resolve => setImmediate(resolve))
  return app._instance.subTree.component.setupState
}

function snapshot(fields = {}) {
  return { id: 1, realmOrder: 1, exp: 120, spiritStones: 0, items: [],
    idleSettledAt: new Date(epoch).toISOString(), idleExpPerSec: .126, idleStonesPerSec: .015, ...fields }
}

function preview(fields = {}) {
  return { currentRealm: { order: 1 }, nextRealm: { order: 2 }, expRequired: 120, breakthroughStones: 0,
    ready: true, actionLocked: false, baseRate: .92, pillOptions: [], ...fields }
}

function basicPill(owned) {
  return { code: 'elixir_breakthrough', requiredRealmOrder: 1, bonus: .2, owned, effectivePills: 1,
    available: true, maxPills: Math.min(owned, 1), rates: [.92, 1] }
}

test('items and skills share five distinct grade colors with a common fallback', async () => {
  const { outputText } = ts.transpileModule(await readFile(resolve(srcDir, 'utils/rarity.ts'), 'utf8'), {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
  })
  const exports = {}
  runInNewContext(outputText, { exports })
  const { rarityStyle, rarityLabel } = exports
  const grades = ['COMMON', 'UNCOMMON', 'RARE', 'EPIC', 'LEGENDARY'].map(rarity => ({ rarity }))
  const color = entry => rarityStyle(entry)['--rarity-color']
  assert.deepEqual(grades.map(rarityLabel), ['凡品', '灵品', '玄品', '地品', '天品'])
  assert.equal(new Set(grades.map(color)).size, grades.length)
  assert.equal(color(undefined), color(grades[0]))
  assert.equal(color({ rarity: 'unknown' }), color(grades[0]))
})

test('bag and skill cards preserve rarity colors under the hall theme and selection', async () => {
  const painted = new Set()
  for (const sheet of ['collection', 'halls']) {
    const css = postcss.parse(await readFile(resolve(srcDir, 'styles', sheet + '.css'), 'utf8'))
    css.walkRules(rule => {
      for (const selector of rule.selectors) {
        if (selector.includes('.wc-collection') && selector.includes('button:is(') && selector.includes(':hover')) {
          assert.match(selector, /:not\([^)]*\.wc-item-card/, 'generic gold hover must exclude the cards')
        }
        if (!/\.wc-item-card\b(?:[.:]\S*)?(?: (?:> )?strong)?$/.test(selector)) continue
        rule.walkDecls(/^(border(-color)?|background(-image)?|color)$/, decl => {
          assert.match(decl.value, /var\(--rarity-color/, selector + ' ' + decl.prop)
          painted.add(decl.prop.split('-')[0])
        })
      }
    })
  }
  assert.deepEqual(painted, new Set(['border', 'background', 'color']))
})

test('skill shelf keeps the selected skill across slot changes and clears it on filtering', async t => {
  const skills = [
    { code: 'breath', type: 'CULTIVATION', name: '引气诀', unlockRealmOrder: 1 },
    { code: 'qi', type: 'COMBAT', name: '青锋剑气', description: '飞剑', unlockRealmOrder: 1 },
    { code: 'ward', type: 'COMBAT', name: '护体金光', unlockRealmOrder: 1 },
  ]
  const player = vue.reactive({ player: snapshot({
    skills: skills.map(s => ({ skillCode: s.code, level: 1, proficiency: 11, isMainCultivation: s.code === 'breath' })),
    items: [{ itemCode: 'scroll', status: 'BAG', quantity: 2 }],
  }), refresh: async () => {} })
  const calls = []
  const panel = await mount(t, 'SkillsPanel.vue', async (path, body) => {
    calls.push([path, body.skillCode, body.slot])
    player.player.skills.find(s => s.skillCode === body.skillCode).combatSlot = body.slot
    return { message: '已同步' }
  }, player, undefined, {}, { skills, items: [{ code: 'scroll', learnsSkillCode: 'heal' }] })
  assert.equal(panel.visibleSkills.length, 3)
  assert.equal(panel.focusSkill, undefined)
  assert.equal(panel.unreadScrollCount, 2)
  panel.selectSkill('ward')
  await panel.setSlot('ward', 2)
  assert.equal(panel.focusSkill.skill.code, 'ward')
  assert.equal(panel.focusSkill.rank.level, 2)
  assert.equal(panel.combatSlots[1].owned.skillCode, 'ward')
  panel.selectSkill('ward')
  assert.ok(panel.detailsOpen)
  panel.search = ' 飞剑 '
  await vue.nextTick()
  assert.equal(panel.focusSkill, undefined)
  assert.equal(panel.detailsOpen, false)
  assert.deepEqual(Array.from(panel.visibleSkills, entry => entry.skill.code), ['qi'])
  panel.filter = 'CULTIVATION'
  assert.equal(panel.visibleSkills.length, 0)
  panel.clearFilters()
  await vue.nextTick()
  assert.equal(panel.visibleSkills.length, 3)
  player.player.activeTribulation = {}
  await panel.setSlot('ward', null)
  assert.equal(calls.length, 1)
  player.player.activeTribulation = null
  await panel.setSlot('ward', null)
  assert.deepEqual(calls, [['/skill/slot', 'ward', 2], ['/skill/slot', 'ward', null]])
})

test('journey keeps locked and unlocked open-world regions and leaves secret gates to the trial page', async t => {
  const regions = [
    { code: 'home', type: 'OPEN_WORLD', unlocked: true },
    { code: 'raid', type: 'SECRET_REALM', unlocked: true },
    { code: 'mountain', type: 'OPEN_WORLD', unlocked: false },
    { code: 'abyss', type: 'SECRET_REALM', unlocked: false },
  ]
  const route = vue.reactive({ path: '/explore', query: {} })
  const panel = await mount(t, '../views/JourneyView.vue', async () => ({ regions, currentRegionCode: 'home' }),
    { player: snapshot() }, undefined, {}, { regions }, route)
  assert.deepEqual(Array.from(panel.regions, r => r.code), ['home', 'mountain'])
  assert.equal(panel.regions[1].unlocked, false)
  assert.equal(regions.length, 4)
  route.path = '/secret'
  assert.equal(panel.soloTrial, false)
  route.query = { trial: 'solo' }
  assert.equal(panel.soloTrial, true)
  route.query = { region: 'raid' }
  assert.equal(panel.soloTrial, false)
})

test('legacy solo links open the single-player tab of the same secret realm route', async () => {
  const source = await readFile(resolve(srcDir, 'router.ts'), 'utf8')
  const { outputText } = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
  })
  const imports = {
    'vue-router': { createRouter, createWebHistory: createMemoryHistory },
    './services/authSession': { captureLaunch() {}, isPlatformSession: () => false },
    './services/playerDeath': { hasPlayerDied: () => false, holdBattleForDeath: () => false },
    './stores/game': {
      useAuthStore: () => ({ token: 'test', role: 'PLAYER' }),
      useGameDataStore: () => ({ async load() {} }),
      usePlayerStore: () => ({ player: snapshot() }),
    },
  }
  const exports = {}
  runInNewContext(outputText, { exports, require: id => id.endsWith('.vue') ? { default: {} } : imports[id] })
  const { router } = exports
  await router.push('/solo-dungeon')
  assert.equal(router.currentRoute.value.fullPath, '/secret?trial=solo')
  const solo = router.currentRoute.value.matched.at(-1)
  await router.push('/secret')
  assert.equal(router.currentRoute.value.matched.at(-1), solo)
  assert.equal(router.currentRoute.value.query.trial, undefined)
})

test('ranking pages preserve the original ranks and filter peers before slicing ten at a time', async t => {
  const entries = Array.from({ length: 50 }, (_, i) => ({
    rank: i + 1, playerId: i + 1, daoName: '道友' + i, avatarCode: 'cyan', realmName: '炼气',
    realmOrder: i % 2 + 1, exp: 1, sectName: '', sectTitle: '', metricValue: 50 - i,
  }))
  const player = vue.reactive({ player: snapshot() })
  const requests = []
  const panel = await mount(t, 'RankingPanel.vue', async path => {
    requests.push(path)
    return { entries: [...entries], totalPlayers: 83, myRank: entries[0], updatedAt: new Date(epoch).toISOString() }
  }, player)
  const ranks = () => Array.from(panel.shown, e => e.rank)
  assert.equal(panel.shown.length, 10)
  assert.equal(panel.pages, 5)
  const seen = []
  for (let i = 1; i <= 5; i++) {
    panel.page = i
    seen.push(...ranks())
  }
  assert.deepEqual(seen, entries.map(e => e.rank))
  assert.equal(requests.length, 1)
  panel.choose('REALM')
  await new Promise(resolve => setImmediate(resolve))
  assert.equal(panel.page, 1)
  panel.page = 2
  panel.choose('REALM', true)
  assert.equal(panel.page, 1)
  assert.equal(panel.pages, 3)
  assert.deepEqual(ranks(), [3, 5, 7, 9, 11, 13, 15, 17, 19, 21])
  panel.page = 3
  assert.deepEqual(ranks(), [43, 45, 47, 49])
  entries.splice(13)
  panel.nextRefresh = 0
  await panel.refresh()
  assert.equal(panel.page, 1)
  assert.deepEqual(ranks(), [3, 5, 7, 9, 11, 13])
  player.player.realmOrder = 3
  await vue.nextTick()
  assert.deepEqual(ranks(), [])
  assert.equal(panel.page, 1)
  panel.choose('REALM')
  assert.equal(panel.pages, 2)
  assert.equal(panel.shown.length, 10)
})

test('fallen hall requests ten inscriptions per page and resets the page on sort', async t => {
  const requests = []
  const panel = await mount(t, 'FallenHall.vue', async path => {
    requests.push(path)
    return { totalFallen: 21, entries: [], pageSize: 10 }
  }, { player: snapshot() }, undefined, { pageSize: 10 })
  await panel.load(2)
  await panel.load(1, 'REALM')
  assert.equal(panel.pages, 3)
  assert.deepEqual(requests, [
    '/ranking/fallen?sort=LATEST&page=1&pageSize=10',
    '/ranking/fallen?sort=LATEST&page=2&pageSize=10',
    '/ranking/fallen?sort=REALM&page=1&pageSize=10',
  ])
})

test('mail claims and spending update all matching dungeon passes without reloading the page', async t => {
  const player = vue.reactive({ player: { realmOrder: 20, items: [] } })
  const statuses = ['trial', 'trial', 'other'].map(extraPassItemCode => ({
    dungeon: { extraPassItemCode, requiredRealmOrder: 5, dailyExtraLimit: 3 },
    progress: { passOwned: 0, dailyExtra: 0 },
  }))
  const panel = await mount(t, 'SoloDungeonPanel.vue', async path => path === '/solo-dungeons' ? statuses : [], player)
  const [first, second, other] = panel.statuses
  assert.equal(panel.canAdd(first), false)
  const pass = { itemCode: 'trial', quantity: 1, status: 'BAG', category: 'TOKEN' }
  player.player = { ...player.player, items: [pass, { ...pass, quantity: 2 }, { ...pass, status: 'MARKET' }] }
  assert.equal(panel.passOwned(first), 3)
  assert.equal(panel.passOwned(second), 3)
  assert.equal(panel.canAdd(second), true)
  assert.equal(panel.canAdd(other), false)
  first.progress.dailyExtra = 3
  assert.equal(panel.canAdd(first), false)
  player.player.items = []
  assert.equal(panel.passOwned(second), 0)
  assert.equal(panel.canAdd(second), false)
})

test('failed breakthrough records the server message exactly once', async t => {
  const player = vue.reactive({ player: snapshot({ realmOrder: 5 }), async refresh() {} })
  const logs = []
  const message = '破境未成，损失修为 672，消耗破境丹 1 颗。'
  const api = async path => {
    if (path === '/v1/player/breakthrough-preview') return preview({
      currentRealm: { order: 5 }, nextRealm: { order: 6 }, pillOptions: [basicPill(1)],
    })
    assert.equal(path, '/v1/player/breakthrough')
    return { success: false, message, expLost: 672, pillsUsed: 1, unlockedRegions: [], player: player.player }
  }
  const panel = await mount(t, 'BreakthroughControl.vue', api, player, text => logs.push(text), { now: epoch })
  await panel.show()
  panel.pillCount = 1
  await panel.submit()
  assert.deepEqual(logs, [message])
})

test('breakthrough offers only the useful doses and suggests one when five are owned', async t => {
  let owned = 5
  const player = vue.reactive({ player: snapshot(), async refresh() {} })
  const panel = await mount(t, 'BreakthroughControl.vue', async () => preview({ pillOptions: [basicPill(owned)] }),
    player, undefined, { now: epoch })
  await panel.show()
  assert.equal(panel.maxPills, 1)
  assert.equal(panel.pillCount, 1)
  assert.equal(panel.rate, 1)
  panel.setPills({ target: { value: '0' } })
  await panel.loadPreview()
  assert.equal(panel.pillCount, 0)
  assert.equal(panel.rate, .92)
  panel.setPills({ target: { value: '5' } })
  assert.equal(panel.pillCount, 1)
  owned = 0
  await panel.refreshPreview()
  assert.equal(panel.pillCount, 0)
  assert.equal(panel.maxPills, 0)
  owned = 5
  await panel.refreshPreview()
  assert.equal(panel.maxPills, 1)
  assert.equal(panel.pillCount, 0)
})

test('pending idle experience closes the gap and double-click settles once before separate confirmation', async t => {
  const requests = [], logs = []
  let exp = 108
  let finishSettlement
  const settlement = new Promise(resolve => { finishSettlement = resolve })
  const props = vue.reactive({ now: epoch + 94_000 })
  const player = vue.reactive({ player: snapshot({ exp }),
    async refresh() { requests.push('refresh'); this.player.exp = exp } })
  const panel = await mount(t, 'BreakthroughControl.vue', async (path, body) => {
    requests.push(path)
    if (path === '/idle/settle') {
      await settlement
      exp = 120
      return { rewards: { exp: 12, spiritStones: 1 } }
    }
    if (path === '/v1/player/breakthrough-preview') return preview({ ready: exp >= 120, pillOptions: [basicPill(5)] })
    assert.equal(path, '/v1/player/breakthrough')
    assert.equal(body.pillCount, 0)
    return { success: true, player: snapshot({ realmOrder: 2 }), unlockedRegions: [] }
  }, player, message => logs.push(message), props)
  await panel.show()
  panel.setPills({ target: { value: '0' } })
  assert.equal(panel.resources[0].pending, 11)
  assert.equal(panel.resources[0].missing, 1)
  assert.equal(panel.canSettle, false)
  await panel.submit()
  assert.deepEqual(requests, ['refresh', '/v1/player/breakthrough-preview'])
  props.now = epoch + 96_000
  await vue.nextTick()
  assert.equal(panel.resources[0].pending, 12)
  assert.equal(panel.resources[0].missing, 0)
  assert.equal(panel.canSettle, true)
  assert.equal(panel.canConfirm, false)
  requests.length = 0
  const first = panel.settleAndRefresh()
  await panel.settleAndRefresh()
  await panel.submit()
  assert.equal(panel.canConfirm, false)
  assert.deepEqual(requests, ['/idle/settle'])
  finishSettlement()
  await first
  assert.deepEqual(requests, ['/idle/settle', 'refresh', '/v1/player/breakthrough-preview'])
  assert.deepEqual(logs, ['收功归元。修为 +12，灵石 +1。'])
  assert.equal(panel.open, true)
  assert.equal(panel.canConfirm, true)
  assert.equal(panel.pillCount, 0)
  await panel.submit()
  assert.equal(requests[3], '/v1/player/breakthrough')
})

test('stone shortfall and action locks disable confirmation, and settle failure refreshes without enabling retry', async t => {
  const requests = []
  let cost = 3
  let actionLocked = false
  const props = vue.reactive({ now: epoch + 96_000, disabled: false })
  const player = vue.reactive({ player: snapshot({ exp: 108 }), async refresh() { requests.push('refresh') } })
  const panel = await mount(t, 'BreakthroughControl.vue', async path => {
    requests.push(path)
    if (path === '/idle/settle') throw new Error('收功请求失败')
    assert.equal(path, '/v1/player/breakthrough-preview')
    return preview({ breakthroughStones: cost, ready: false, actionLocked })
  }, player, undefined, props)
  await panel.show()
  assert.equal(panel.resources[1].missing, 2)
  assert.equal(panel.canSettle, false)
  assert.equal(panel.canConfirm, false)
  cost = 1
  actionLocked = true
  await panel.refreshPreview()
  assert.equal(panel.canSettle, false)
  assert.equal(panel.canConfirm, false)
  actionLocked = false
  await panel.refreshPreview()
  assert.equal(panel.canSettle, true)
  props.disabled = true
  await vue.nextTick()
  assert.equal(panel.canSettle, false)
  assert.equal(panel.canConfirm, false)
  props.disabled = false
  await vue.nextTick()
  await new Promise(resolve => setImmediate(resolve))
  requests.length = 0
  await panel.settleAndRefresh()
  await panel.settleAndRefresh()
  assert.deepEqual(requests, ['/idle/settle', 'refresh'])
  assert.equal(panel.error, '收功请求失败')
  assert.equal(panel.canConfirm, false)
  assert.equal(panel.canSettle, false)
  await panel.refreshPreview()
  assert.equal(panel.canSettle, true)
})

for (const requiresTribulation of [false, true]) {
  const gate = requiresTribulation ? '/v1/player/tribulation/start' : '/v1/player/breakthrough'
  test(gate + ' refreshes balances on conflict and never retries a spend', async t => {
    const requests = []
    let owned = 1
    const player = vue.reactive({ player: snapshot(), async refresh() {
      requests.push('refresh')
      this.player.items = owned ? [{ id: 5, itemCode: 'elixir_breakthrough', quantity: owned, status: 'BAG' }] : []
    } })
    const panel = await mount(t, 'BreakthroughControl.vue', async (path, body) => {
      requests.push(path)
      if (path === '/v1/player/breakthrough-preview') return preview({ requiresTribulation, pillOptions: [basicPill(owned)] })
      assert.equal(path, gate)
      assert.equal(body.pillCount, 1)
      owned = 0
      throw new Error('破境丹不足')
    }, player, undefined, { now: epoch })
    await panel.show()
    requests.length = 0
    await panel.submit()
    await panel.submit()
    assert.deepEqual(requests, [gate, 'refresh'])
    assert.equal(player.player.items.length, 0)
    assert.equal(panel.error, '破境丹不足')
    assert.equal(panel.canConfirm, false)
    await panel.refreshPreview()
    assert.equal(panel.pillCount, 0)
    assert.equal(panel.canConfirm, true)
    assert.equal(requests.filter(path => path === gate).length, 1)
  })
}

function loadIdleRewards() {
  const code = readFileSync(resolve(srcDir, 'utils', 'idleRewards.ts'), 'utf8')
  const { outputText } = ts.transpileModule(code, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS } })
  const exports = {}
  runInNewContext(outputText, { exports })
  return exports
}

test('idle preview uses the server sample even if the browser clock is ahead or behind', () => {
  const { pendingIdleRewards } = loadIdleRewards()
  for (const skew of [2_000, -30_000]) {
    const server = epoch + 94_000
    const received = server + skew
    const player = snapshot({ idleServerTime: server, idleReceivedAt: received })
    assert.equal(pendingIdleRewards(player, received).exp, 11)
    assert.equal(pendingIdleRewards(player, received + 2_000).exp, 12)
    assert.equal(pendingIdleRewards(player, received + 99_000_000).seconds, 43_200)
    const incense = { ...player, expBuffStartedAt: new Date(epoch + 84_000).toISOString(),
      expBuffUntil: new Date(server).toISOString(), expBuffRatio: 1 }
    assert.equal(pendingIdleRewards(incense, received).exp, 13)
  }
})

test('pending idle resources include both persisted fractions and overlap only the boosted seconds', () => {
  const exports = loadIdleRewards()
  const player = snapshot({ idleExpRemainder: .284, idleStonesRemainder: .51 })
  const reward = exports.pendingIdleRewards(player, epoch + 34_000)
  assert.equal(reward.exp, 4)
  assert.equal(reward.spiritStones, 1)
  const boosted = exports.pendingIdleRewards({ ...player, expBuffStartedAt: new Date(epoch + 5_000).toISOString(),
    expBuffUntil: new Date(epoch + 15_000).toISOString(), expBuffRatio: .5 }, epoch + 34_000)
  assert.equal(boosted.exp, 5)
  assert.equal(boosted.spiritStones, 1)
})

test('registration renders the risk notice before the submit button', async () => {
  const source = await readFile(new URL('../src/views/AuthView.vue', import.meta.url), 'utf8')
  const template = parse(source).descriptor.template.content
  assert.ok(template.indexOf('<HardcoreNotice') < template.indexOf('type="submit"'))
  assert.match(template, /<HardcoreNotice v-if="mode === 'register'" registration/)
  assert.doesNotMatch(template, /type="checkbox"/)
  const notice = parse(await readFile(new URL('../src/components/HardcoreNotice.vue', import.meta.url), 'utf8')).descriptor.template.content
  assert.match(notice, /risk-summary[\s\S]*共用网络[\s\S]*永久删除[\s\S]*<details>\s*<summary>/)
})

const marketItem = (id, fields = {}) => ({
  id, status: 'BAG', category: 'MATERIAL', itemCode: 'mat_spirit_herb', quantity: 5, extraData: {}, ...fields,
})
async function sellPanel(t, options = {}) {
  const items = options.items ?? [marketItem(1), marketItem(2)]
  const player = vue.reactive({ player: snapshot({ items }), async refresh() {} })
  const calls = []
  const api = async (path, body) => {
    if (path === '/market/prices') return options.prices ? options.prices() : [
      { itemCode: 'mat_spirit_herb', baseUnitPrice: 10, suggestedUnitPrice: 9, discountPercent: 10, activeListings: 4, activeQuantity: 5 },
    ]
    if (path === '/market/my-listings') return Array(options.lots ?? 0).fill({})
    assert.equal(path, '/market/listings')
    calls.push({ ...body })
    return { id: 8 }
  }
  const panel = await mount(t, 'MarketSellModal.vue', api, player, undefined, { initialItemId: options.id }, { items: gameData('items') })
  return { panel, calls, player }
}

test('寄售选物只列储物袋可售物品，同名物品按实例选择，须确认后提交', async t => {
  const equip = { category: 'EQUIP', itemCode: 'equip_jade_sword', quantity: 1 }
  const { panel, calls } = await sellPanel(t, { items: [
    marketItem(1), marketItem(2), marketItem(3, { quantity: 0 }), marketItem(4, { status: 'LISTED' }),
    marketItem(5, { ...equip, status: 'EQUIPPED' }), marketItem(6, { ...equip, extraData: { pendingAffixes: [] } }),
    marketItem(7, { ...equip, quantity: 2 }), marketItem(8, equip),
  ] })
  assert.deepEqual(Array.from(panel.bag, item => item.id), [1, 2, 8])
  assert.equal(panel.chosen, undefined)
  panel.search = '玉剑'
  assert.deepEqual(Array.from(panel.visible, item => item.id), [8])
  panel.search = ''
  await panel.choose(2)
  assert.equal(calls.length, 0)
  assert.equal(panel.price, 9)
  panel.quantity = 4
  assert.equal(panel.price, 36)
  assert.equal(panel.tax, 1)
  panel.price = 43
  panel.quantity = 3
  assert.equal(panel.price, 43)
  await panel.reloadPrices()
  assert.equal(panel.price, 43)
  panel.applySuggestion()
  assert.equal(panel.price, 27)
  await Promise.all([panel.submit(), panel.submit()])
  assert.deepEqual(calls, [{ itemId: 2, quantity: 3, priceStones: 27 }])
})

test('储物袋寄售预选确切物品，不会在物品消失后误卖同名物品', async t => {
  const { panel, player, calls } = await sellPanel(t, { id: 2 })
  assert.equal(panel.chosen.id, 2)
  assert.equal(panel.price, 9)
  player.player.items.pop()
  await panel.submit()
  assert.equal(calls.length, 0)
  assert.equal(panel.chosen, undefined)
})

test('储物袋在寄售完成后同步余量，资料同步失败时锁定操作，重试只刷新角色', async t => {
  let reads = 0
  const player = vue.reactive({ player: snapshot({ items: [marketItem(9)] }), async refresh() {
    if (++reads === 1) this.player.items[0].quantity = 2
    else if (reads === 2) throw new Error('暂时离线')
    else this.player.items = []
  } })
  const logs = []
  const bag = await mount(t, 'InventoryPanel.vue', () => assert.fail('不能重复上架'), player,
    text => logs.push(text), {}, { items: gameData('items') }, { query: {} })
  bag.selectedId = 9
  bag.detailsOpen = true
  bag.sell()
  assert.equal(bag.listingId, 9)
  await bag.listed()
  assert.equal(bag.detailsOpen, false)
  assert.equal(bag.listingId, undefined)
  assert.equal(bag.selected.quantity, 2)
  bag.sell()
  await bag.listed()
  assert.ok(bag.needsRefresh && bag.actionLocked)
  bag.sell()
  assert.equal(bag.listingId, undefined)
  await bag.run(bag.refresh)
  assert.equal(bag.selectedId, null)
  assert.equal(bag.actionLocked, false)
  assert.equal(logs.length, 2)
})

test('整单校验会阻止数量或总价越界、满摊位和渡劫期间的寄售', async t => {
  const { panel, calls, player } = await sellPanel(t, { id: 1, items: [marketItem(1, { quantity: 20_000_000 })] })
  for (const n of [0, 1.2, 20_000_001, 20_000_000]) { panel.quantity = n; await panel.submit() }
  panel.quantity = 1
  for (const n of [0, 1.2, 100_000_000]) { panel.price = n; await panel.submit() }
  player.player.activeTribulation = {}
  panel.price = 100
  await panel.submit()
  assert.equal(calls.length, 0)
  const full = await sellPanel(t, { id: 1, lots: 10 })
  await full.panel.submit()
  assert.equal(full.calls.length, 0)
})

test('行情暂不可用时不以一灵石兜底，仍可自行定价', async t => {
  const { panel, calls } = await sellPanel(t, { id: 1, prices: () => { throw new Error('行情不可用') } })
  assert.equal(panel.price, '')
  await panel.submit()
  assert.equal(calls.length, 0)
  panel.price = 1
  assert.equal(panel.tax, 0)
  await panel.submit()
  assert.deepEqual(calls, [{ itemId: 1, quantity: 1, priceStones: 1 }])
})

test('同名法器在公共单价上按各自词条与淬炼等级估价，重选后清除上一件的手动价格', async t => {
  const equip = { category: 'EQUIP', itemCode: 'equip_jade_sword', quantity: 1 }
  const { panel } = await sellPanel(t, {
    items: [marketItem(1, equip), marketItem(2, { ...equip, extraData: { affixes: [{}, {}], enhanceLevel: 3 } })],
    prices: () => [{ itemCode: equip.itemCode, baseUnitPrice: 300, suggestedUnitPrice: 270 }],
  })
  await panel.choose(1)
  assert.equal(panel.unit, 270)
  panel.price = 8888
  await panel.choose(2)
  assert.equal(panel.unit, 549)
  assert.equal(panel.price, 549)
})

test('公共价格表无需持有物品，加载失败后可重试，刷新保留搜索条件', async t => {
  let reads = 0
  const items = gameData('items')
  const panel = await mount(t, 'MarketPriceTable.vue', async path => {
    assert.equal(path, '/market/prices')
    if (++reads === 1) throw new Error('网络中断')
    return items.map(item => ({ itemCode: item.code, suggestedUnitPrice: item.marketBasePrice, activeQuantity: reads }))
  }, {}, undefined, {}, { items })
  assert.equal(panel.priceError, true)
  await panel.reloadPrices()
  assert.equal(panel.visible.length, items.length)
  panel.search = ' 百年灵草 '
  assert.equal(panel.visible.length, 1)
  assert.equal(panel.visible[0].itemCode, 'mat_spirit_herb')
  await panel.reloadPrices()
  assert.equal(panel.visible[0].activeQuantity, 3)
  panel.search = '无此物品'
  assert.equal(panel.visible.length, 0)
})

test('eight-lot market shelves span API pages without omitting or repeating boundary listings', async t => {
  const lots = Array.from({ length: 43 }, (_, i) => ({ id: i + 1 }))
  const api = path => {
    if (path === '/market/my-listings') return []
    const page = Number(new URL(path, 'http://localhost').searchParams.get('page'))
    return { page, pageSize: 20, total: lots.length, listings: lots.slice(20 * (page - 1), 20 * page) }
  }
  const panel = await mount(t, 'MarketPanel.vue', api, { player: snapshot() })
  const shown = []
  for (let page = 1; page <= 6; page++) {
    panel.page = page
    await panel.load()
    assert.equal(panel.pages, 6)
    assert.equal(panel.rows.length, page < 6 ? 8 : 3)
    shown.push(...panel.rows.map(lot => lot.id))
  }
  assert.deepEqual(shown, lots.map(lot => lot.id))
  lots.splice(39)
  await panel.load()
  assert.equal(panel.page, 5)
  assert.equal(panel.rows.at(-1).id, 39)
})

test('alchemy revalidates resources after each recipe and never retries an uncertain brew', async t => {
  const item = { itemCode: 'herb', quantity: 6, status: 'BAG' }
  const player = vue.reactive({ player: snapshot({ items: [item], spiritStones: 40 }), async refresh() {} })
  const log = []
  let calls = 0
  const api = async (path, body) => {
    if (path === '/alchemy/status') return { alchemyRank: 'JUNIOR_ALCHEMIST' }
    if (path === '/alchemy/recipes') return [{ name: '回春丹', code: 'hp', unlocked: true, requiredRealmOrder: 1,
      spiritStones: 8, materials: [{ itemCode: 'herb', quantity: 2 }] }]
    assert.equal(path, '/alchemy/brew')
    assert.equal(body.recipeCode, 'hp')
    if (++calls === 2) throw new Error('unable to confirm')
    player.player.items[0].quantity -= 2
    return { success: true, quantity: 1 }
  }
  const panel = await mount(t, 'AlchemyFurnace.vue', api, player, message => log.push(message))
  assert.equal(panel.capacity, 3)
  for (const invalid of [0, 1.5, 4]) {
    panel.batch = invalid
    await panel.brew()
    assert.equal(calls, 0)
  }
  panel.batch = 3
  await panel.brew()
  assert.equal(calls, 2)
  assert.equal(log.length, 1)
  assert.equal(panel.capacity, 2)
  assert.equal(panel.error, 'unable to confirm')
  assert.equal(panel.busy, false)
})

test('the idle picker settles once per unlocked change and uses the correct cover for all twelve regions', async t => {
  const regions = gameData('regions').map(r => ({ ...r, unlocked: r.requiredRealmOrder <= 15 }))
  const player = vue.reactive({ player: snapshot({ idleRegionCode: 'wild_bluestone' }), async refresh() {} })
  const changes = []
  const api = async (path, body) => {
    if (path === '/explore/regions') return { regions, currentRegionCode: 'mist_bamboo' }
    assert.equal(path, '/idle/switch-region')
    changes.push(body.regionCode)
    player.player.idleRegionCode = body.regionCode
    return { rewards: { exp: 12, spiritStones: 3 } }
  }
  const panel = await mount(t, '../views/JourneyView.vue', api, player, undefined, {}, { regions }, { path: '/idle', query: {} })
  assert.equal(panel.regions.length, 12)
  for (const r of panel.regions) assert.equal(panel.idleCover(r), r.idleCover)
  assert.equal(panel.idleCover(), 'scenes/灵泉洞府.webp')
  assert.equal(panel.idleCover({ code: 'wild_bluestone', background: 'field' }), 'scenes/灵泉洞府.webp')
  assert.equal(panel.idleCover({ code: 'other', background: 'field' }), 'field')
  const go = code => panel.switchRegion(panel.regions.find(r => r.code === code))
  await go('wild_bluestone')
  await go('primordial_chaos_wilds')
  await Promise.all([go('frost_mirror_valley'), go('frost_mirror_valley')])
  assert.deepEqual(changes, ['frost_mirror_valley'])
  assert.equal(panel.currentRegion.name, '寒渊镜谷')
})

test('the bag groups every new material, key and elixir by its actual category', async t => {
  const items = gameData('items')
  const player = { player: snapshot({ items: items.slice(127).map((i, id) =>
    ({ ...i, id, quantity: 1, status: 'BAG', itemCode: i.code })) }) }
  const bag = await mount(t, 'InventoryPanel.vue', assert.fail, player, undefined, {}, { items }, { query: {} })
  for (const [key, count] of Object.entries({ ELIXIR: 100, TOKEN: 5, MATERIAL: 20, BOOK: 0 })) {
    bag.filter = key
    assert.equal(bag.visibleItems.length, count)
    assert.ok(bag.visibleItems.every(i => i.category === key && bag.config(i).icon))
  }
})

test('all 142 recipes combine effect, certification, rarity and ingredient search without batch drift', async t => {
  const bundle = Object.fromEntries(['items', 'events', 'bosses', 'monsters', 'regions', 'realms'].map(n => [n, gameData(n)]))
  bundle.soloDungeons = gameData('solo_dungeons')
  const recipes = gameData('recipes').map(r => ({ ...r, unlocked: true }))
  const herb = (itemCode, quantity, status = 'BAG') => ({ itemCode, quantity, status })
  const stock = [herb('mat_spirit_herb', 1), herb('mat_spirit_herb', 3), herb('mat_monster_core', 2),
    herb('mat_cinnabar_spirit_sand', 2), herb('mat_spirit_dew', 2, 'LISTED')]
  const player = vue.reactive({ player: snapshot({ realmOrder: 24, items: stock, spiritStones: 24 }), async refresh() {} })
  const brewed = []
  const api = async (path, body) => {
    if (path === '/alchemy/status') return { alchemyRank: 'GRANDMASTER_ALCHEMIST' }
    if (path === '/alchemy/recipes') return recipes
    if (path === '/v1/player/breakthrough-preview') return { pillOptions: [] }
    assert.equal(path, '/alchemy/brew')
    brewed.push(body.recipeCode)
    player.player.items[3].quantity = 0
    player.player.items[4].status = 'BAG'
    return { success: true, quantity: 1 }
  }
  const s = await mount(t, 'AlchemyFurnace.vue', api, player, undefined, {}, bundle)
  const seen = new Set()
  assert.equal(s.visibleRecipes.length, 142)
  for (const [effect, size] of Object.entries({ 气血灵力: 41, 战斗增益: 49, 永久淬体: 21, 破境渡劫: 18, 悟道秘境: 13 })) {
    s.category = effect
    assert.equal(s.visibleRecipes.length, size)
    for (const r of s.visibleRecipes) seen.add(r.code)
  }
  assert.equal(seen.size, 142)
  s.category = '气血灵力'
  s.rankFilter = 'JUNIOR_ALCHEMIST'
  s.rarity = 'COMMON'
  s.keyword = ' 活血 '
  assert.equal(s.recipe.name, '活血散')
  s.keyword = '朱砂'
  assert.ok(s.visibleRecipes.some(r => r.name === '活血散'))
  assert.ok(s.sources.get('mat_cinnabar_spirit_sand').includes('幽篁幻境'))
  assert.ok(s.sources.get('mat_scorching_grass').includes('幽篁幻境'))
  s.clearFilters()
  s.craftable = true
  assert.equal(s.quantity('mat_spirit_dew'), 0)
  assert.equal(s.quantity('mat_spirit_herb'), 4)
  s.selectRecipe('recipe_hp_v2_01')
  assert.equal(s.capacity, 2)
  s.batch = 2
  await s.brew()
  assert.deepEqual(brewed, ['recipe_hp_v2_01'])
  assert.match(s.report, /活血散/)
  assert.ok(s.visibleRecipes.some(r => r.name === '回春丹'))
  assert.equal(s.recipe, undefined)
  assert.equal(s.capacity, 0)
  s.clearFilters()
  assert.equal(s.visibleRecipes.length, 142)
})
