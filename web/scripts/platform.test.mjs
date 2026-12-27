import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'
import { runInNewContext } from 'node:vm'
import ts from 'typescript'

const source = await readFile(new URL('../src/services/authSession.ts', import.meta.url), 'utf8')
const code = ts.transpileModule(source, {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
}).outputText

function storage() {
  const data = new Map()
  return {
    getItem: key => data.get(key) ?? null,
    setItem: (key, value) => data.set(key, value),
    removeItem: key => data.delete(key),
  }
}

function boot(path, { local = storage(), tab = storage(), embedded = false, blocked = false } = {}) {
  const window = { location: { href: 'https://game.example.com' + path } }
  window.self = window
  window.top = embedded ? {} : window
  for (const [name, value] of [['localStorage', local], ['sessionStorage', tab]]) {
    Object.defineProperty(window, name, { get() { if (blocked) throw new Error('storage blocked'); return value } })
  }
  const history = { replaceState(_, __, next) { window.location.href = new URL(next, window.location.href).href } }
  const exports = {}
  runInNewContext(code, { window, history, URL, URLSearchParams, exports })
  exports.captureLaunch()
  return { ...exports, href: window.location.href }
}

test('fragment and query are consumed once, with no credentials left in history', () => {
  const push = boot('/game#ly_ticket=once')
  assert.equal(push.href, 'https://game.example.com/game')
  assert.equal(push.takeLaunch().sessionToken, 'once')
  assert.equal(push.takeLaunch(), undefined)
  const query = boot('/game?ly_game=game&ly_ticket=gt_ex%2Bample&ly_lang=zh-CN')
  assert.equal(query.href, 'https://game.example.com/game')
  const launch = query.takeLaunch()
  assert.equal(launch.ticket, 'gt_ex+ample')
  assert.equal(launch.gameId, 'game')
})

test('reject mixed or incomplete credentials without reusing a previous identity', () => {
  for (const path of ['?ly_ticket=one', '?ly_game=game', '?ly_ticket=a&ly_game=g#ly_ticket=b',
    '#ly_ticket=a&ly_ticket=b', '?ly_game=a&ly_game=b&ly_ticket=c', '#ly_ticket=']) {
    const tab = storage()
    tab.setItem('wangchen-token', 'previous')
    const session = boot('/game' + path, { tab })
    assert.equal(session.takeLaunch(), undefined)
    assert.equal(session.readToken(), '')
    assert.equal(session.href, 'https://game.example.com/game')
  }
})

test('platform refresh, logout and death do not overwrite standalone credentials', () => {
  const local = storage(), tab = storage()
  boot('/login', { local }).saveSession('original', 'GM', false)
  const launch = boot('/game#ly_ticket=once', { local, tab })
  assert.equal(launch.readToken(), '')
  assert.equal(launch.readRole(), 'PLAYER')
  launch.saveSession('player', 'PLAYER', true)
  const refreshed = boot('/idle', { local, tab })
  assert.equal(refreshed.readToken(), 'player')
  refreshed.clearSession()
  assert.equal(refreshed.readToken(), '')
  assert.equal(boot('/idle', { local }).readToken(), 'original')
  assert.equal(boot('/idle', { local, embedded: true }).readToken(), '')
})

test('embedded pages can play without browser storage', () => {
  const frame = boot('/game#ly_ticket=once', { embedded: true, blocked: true })
  frame.saveSession('memory', 'PLAYER', true)
  assert.equal(frame.readToken(), 'memory')
  frame.clearSession()
  assert.equal(frame.readToken(), '')
})
