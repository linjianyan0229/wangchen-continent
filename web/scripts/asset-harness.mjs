import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { runInNewContext } from 'node:vm'
import ts from 'typescript'
import * as vue from 'vue'

export const localPath = key => '/assets/' + key.split('/').map(encodeURIComponent).join('/')

const modules = new Map()
for (const name of ['utils/cdnAssets', 'utils/assets', 'utils/assetFallback', 'utils/vfxPreload',
  'components/battle/battleChoreography', 'composables/useSceneBackground', 'composables/usePreferences']) {
  const source = await readFile(new URL('../src/' + name + '.ts', import.meta.url), 'utf8')
  const { outputText, diagnostics } = ts.transpileModule(source.replace('import.meta.env.VITE_ASSET_BASE_URL', 'globalThis.__assetBaseUrl'), {
    fileName: name + '.ts', reportDiagnostics: true,
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
  })
  assert.deepEqual(diagnostics, [])
  modules.set(name, outputText)
}

export function harness(base = '', savedPreferences = {}) {
  let now = 0, nextTimer = 0, observer, lazy
  const probes = [], timers = new Map(), listeners = new Map(), images = []
  const origin = 'http://localhost:4173'
  class Element {
    querySelectorAll() { return [] }
  }
  class Image extends Element {
    constructor(connected = false) {
      super()
      this.isConnected = connected
      this.dataset = {}
      if (!connected) probes.push(this)
    }
    get src() { return this.url ?? '' }
    set src(value) {
      this.url = new URL(value, origin).href
      this.currentSrc = ''
      this.complete = false
      this.naturalWidth = 0
    }
    removeAttribute(name) { if (name === 'src') this.url = '' }
  }
  const globals = {
    __assetBaseUrl: base, Element, HTMLImageElement: Image, Image,
    document: { documentElement: Object.assign(new Element(), { dataset: {} }), images, addEventListener() {} },
    matchMedia: () => ({ matches: false }),
    localStorage: { getItem: () => JSON.stringify(savedPreferences), setItem() {} },
    window: {
      addEventListener(type, listener, capture) { assert.equal(capture, true); listeners.set(type, listener) },
      removeEventListener(type, listener, capture) {
        assert.equal(capture, true); assert.equal(listeners.get(type), listener); listeners.delete(type)
      },
    },
    MutationObserver: class {
      constructor(callback) { observer = callback }
      observe() {}
      disconnect() { observer = undefined }
    },
    IntersectionObserver: class {
      constructor(callback) { this.callback = callback; this.observed = new Set(); lazy = this }
      observe(image) { this.observed.add(image) }
      unobserve(image) { this.observed.delete(image) }
      disconnect() { this.observed.clear() }
    },
    setTimeout(callback, delay) { timers.set(++nextTimer, { callback, when: now + delay }); return nextTimer },
    clearTimeout(timer) { timers.delete(timer) },
  }
  const loaded = new Map()
  function load(name) {
    if (loaded.has(name)) return loaded.get(name)
    if (name === 'vue') return vue
    assert.ok(modules.has(name), 'Unexpected import ' + name)
    const exports = {}
    runInNewContext(modules.get(name), {
      ...globals, exports, require(path) {
        return load(path.startsWith('.') ? new URL(path, 'https://local.test/' + name).pathname.slice(1) : path)
      },
    }, { filename: name + '.ts' })
    loaded.set(name, exports)
    return exports
  }
  return {
    load, ...load('utils/cdnAssets'), ...load('utils/assets'), ...load('utils/assetFallback'), ...load('composables/useSceneBackground'), probes,
    image(url, loading = 'eager') {
      const image = new Image(true)
      image.loading = loading
      image.src = url
      images.push(image)
      observer?.([{ type: 'childList', addedNodes: [image], removedNodes: [] }])
      return image
    },
    changed(image) { observer?.([{ type: 'attributes', target: image }]) },
    inView(image) {
      assert.ok(lazy.observed.has(image))
      lazy.callback([{ target: image, isIntersecting: true }])
    },
    signal(type, target, source = target.src) {
      target.complete = true
      target.naturalWidth = type === 'load' ? 32 : 0
      target.currentSrc = source
      let stopped = false
      listeners.get(type)?.({ target, stopImmediatePropagation() { stopped = true } })
      return stopped
    },
    advance(ms) {
      const end = now + ms
      for (;;) {
        const entry = [...timers].filter(([, timer]) => timer.when <= end).sort((a, b) => a[1].when - b[1].when)[0]
        if (!entry) break
        const [id, timer] = entry
        now = timer.when
        timers.delete(id)
        timer.callback()
      }
      now = end
    },
    local: key => origin + localPath(key),
  }
}
