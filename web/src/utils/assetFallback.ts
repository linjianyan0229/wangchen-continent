import { availableAssetUrl, recordCdnLoad, resolveAssetFallback } from './assets'
import { CDN_TO_LOCAL_KEY } from './cdnAssets'

const IMAGE_TIMEOUT_MS = 5000
interface ImageProbe {
  pending: Promise<boolean>
  ready: boolean
  frame?: HTMLImageElement
}
const imageProbes = new Map<string, ImageProbe>()

export function isAssetProbedReady(url: string): boolean {
  return imageProbes.get(url)?.ready ?? false
}

function probeImage(url: string): Promise<boolean> {
  const cached = imageProbes.get(url)
  if (cached) return cached.pending
  const image = new Image()
  const pending = new Promise<boolean>(resolve => {
    function finish(loaded: boolean) {
      clearTimeout(timeout)
      image.onload = image.onerror = null
      if (loaded) recordCdnLoad(url)
      resolve(loaded)
    }
    const timeout = setTimeout(() => {
      finish(false)
      image.removeAttribute('src')
    }, IMAGE_TIMEOUT_MS)
    image.onload = async () => {
      clearTimeout(timeout)
      try { await image.decode?.() } catch { /* A loaded image is usable even if decode is unsupported. */ }
      finish(true)
    }
    image.onerror = () => finish(false)
    image.src = url
  })
  const probe: ImageProbe = { pending, ready: false }
  imageProbes.set(url, probe)
  void pending.then(loaded => {
    // A failed local request can be retried later. CDN failures are tracked separately.
    if (!loaded) return imageProbes.delete(url)
    probe.ready = true
    // Retain only the small VFX images between camp and battle. Large scenes
    // remain eligible for eviction as soon as the browser needs the memory.
    if (CDN_TO_LOCAL_KEY.get(url)?.startsWith('vfx/') || url.startsWith('/assets/vfx/')) probe.frame = image
  })
  return pending
}

/** Preload a URL from assetUrl or an asset helper, returning the chosen URL. */
export async function preloadAsset(url: string): Promise<string> {
  const source = availableAssetUrl(url)
  if (!source || typeof Image === 'undefined' || await probeImage(source)) return source
  const local = resolveAssetFallback(source)
  if (!local) return source
  void probeImage(local)
  return local
}

/** Handle image errors before component handlers and bound the wait for stalled requests. */
export function installAssetFallback(): () => void {
  const deadlines = new Map<HTMLImageElement, { url: string; timer: ReturnType<typeof setTimeout> }>()
  const lazy = typeof IntersectionObserver === 'undefined' ? undefined : new IntersectionObserver(entries => {
    for (const { isIntersecting, target } of entries) {
      if (isIntersecting && target instanceof HTMLImageElement) watchImage(target, true)
    }
  }, { rootMargin: '300px' })

  function clearDeadline(image: HTMLImageElement) {
    const pending = deadlines.get(image)
    if (pending) clearTimeout(pending.timer)
    deadlines.delete(image)
  }

  function unwatch(image: HTMLImageElement) {
    lazy?.unobserve(image)
    clearDeadline(image)
  }

  function fallback(image: HTMLImageElement, url: string, event?: Event) {
    if (image.dataset.cdnFallbackFrom === url) return
    const local = resolveAssetFallback(url)
    if (!local) return
    image.dataset.cdnFallbackFrom = url
    event?.stopImmediatePropagation()
    image.src = local
  }

  function watchImage(image: HTMLImageElement, nearViewport = false) {
    const url = image.src
    if (!image.isConnected || !CDN_TO_LOCAL_KEY.has(url) || (image.currentSrc === url && image.complete && image.naturalWidth > 0)) {
      unwatch(image)
      return
    }
    const available = availableAssetUrl(url, !!imageProbes.get(url)?.frame)
    if (available !== url) {
      unwatch(image)
      image.src = available
      return
    }
    if (deadlines.get(image)?.url === url) return
    clearDeadline(image)
    if (image.loading === 'lazy' && lazy && !nearViewport) {
      lazy.observe(image)
      return
    }
    lazy?.unobserve(image)
    const timer = setTimeout(() => {
      deadlines.delete(image)
      if (image.isConnected && image.src === url && !image.complete) fallback(image, url)
    }, IMAGE_TIMEOUT_MS)
    deadlines.set(image, { url, timer })
  }

  function onError(event: Event) {
    const image = event.target
    if (!(image instanceof HTMLImageElement)) return
    const url = image.currentSrc || image.src
    if (url !== image.src) return
    unwatch(image)
    fallback(image, url, event)
  }

  function onLoad(event: Event) {
    const image = event.target
    if (!(image instanceof HTMLImageElement) || image.currentSrc !== image.src) return
    unwatch(image)
    recordCdnLoad(image.currentSrc)
  }

  function eachImage(node: Node, visit: (image: HTMLImageElement) => void) {
    if (node instanceof HTMLImageElement) visit(node)
    else if (node instanceof Element) node.querySelectorAll('img').forEach(visit)
  }

  const observer = new MutationObserver(records => {
    for (const record of records) {
      if (record.type === 'attributes') {
        if (record.target instanceof HTMLImageElement) watchImage(record.target)
        continue
      }
      record.removedNodes.forEach(node => eachImage(node, image => { if (!image.isConnected) unwatch(image) }))
      record.addedNodes.forEach(node => eachImage(node, watchImage))
    }
  })
  window.addEventListener('error', onError, true)
  window.addEventListener('load', onLoad, true)
  observer.observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['src', 'loading'] })
  Array.from(document.images).forEach(image => watchImage(image))
  return () => {
    observer.disconnect()
    lazy?.disconnect()
    for (const image of deadlines.keys()) clearDeadline(image)
    window.removeEventListener('error', onError, true)
    window.removeEventListener('load', onLoad, true)
  }
}
