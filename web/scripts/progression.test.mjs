import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'
import { runInNewContext } from 'node:vm'
import { compileScript, parse } from '@vue/compiler-sfc'
import ts from 'typescript'
import * as vue from 'vue'

// Exercise the panels' real setup functions with a reactive player and stubbed transport.
async function mount(t, filename, api, player, log = () => {}) {
  const source = await readFile(new URL('../src/components/' + filename, import.meta.url), 'utf8')
  const script = compileScript(parse(source, { filename }).descriptor, { id: 'progression-test' })
  const { outputText } = ts.transpileModule(script.content, {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
  })
  const imports = {
    vue, '../api': { api },
    '../stores/game': {
      useGameDataStore: () => ({ bundle: { realms: [], items: [] } }),
      usePlayerStore: () => player, useExploreStore: () => ({ log }),
    },
    '../composables/useActiveBattle': { useActiveBattle: () => ({ inActiveBattle: vue.ref(false) }) },
    '../composables/usePlayerAction': { usePlayerAction: () => ({ busy: vue.ref(false), run: task => task() }) },
  }
  const exports = {}
  runInNewContext(outputText, { exports, require: id => imports[id] ?? {}, clearInterval, clearTimeout }, { filename })
  const renderer = vue.createRenderer({ createComment: () => ({}), insert() {}, remove() {} })
  const app = renderer.createApp({ ...exports.default, render: () => null })
  app.mount({})
  t.after(() => app.unmount())
  await new Promise(resolve => setImmediate(resolve))
  return app._instance.setupState
}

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
  const player = vue.reactive({ player: { realmOrder: 5 }, async refresh() {} })
  const logs = []
  const message = '破境未成，损失修为 672，消耗破境丹 1 颗。'
  const api = async path => {
    if (path === '/v1/player/breakthrough-preview') return {
      currentRealm: { order: 5 }, nextRealm: { order: 6 }, ready: true,
      pillOptions: [{ code: 'elixir_breakthrough', requiredRealmOrder: 1, bonus: .2, owned: 1 }],
    }
    assert.equal(path, '/v1/player/breakthrough')
    return { success: false, message, expLost: 672, pillsUsed: 1, unlockedRegions: [], player: player.player }
  }
  const panel = await mount(t, 'BreakthroughControl.vue', api, player, text => logs.push(text))
  await panel.show()
  panel.pillCount = 1
  await panel.submit()
  assert.deepEqual(logs, [message])
})
