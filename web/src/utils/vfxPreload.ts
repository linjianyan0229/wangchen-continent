import { isAssetProbedReady, preloadAsset } from './assetFallback'
import { availableAssetUrl, hasVfxAsset, vfxAsset } from './assets'

const resolvedVfxUrls = new Map<string, string>()
const pending = new Map<string, Promise<string>>()
const limit = 4
const waiting: Array<() => void> = []
let active = 0

function frameCode(code: string): string {
  return hasVfxAsset(code) ? code.replace(/\.png$/, '') : 'vfx_hit_spark'
}

export function resolvedVfxUrl(code: string): string {
  const frame = frameCode(code)
  const won = resolvedVfxUrls.get(frame)
  return won ? availableAssetUrl(won, true) : vfxAsset(frame)
}

export function isVfxReady(code: string): boolean {
  return isAssetProbedReady(resolvedVfxUrl(code))
}

async function loadFrame(frame: string): Promise<string> {
  // Share slots across camp warm-up, region switches and live raid effects.
  if (active >= limit) await new Promise<void>(resolve => waiting.push(resolve))
  else active++
  try {
    // Resolve at dispatch time so a newly opened CDN circuit applies to queued frames.
    const source = vfxAsset(frame)
    const url = await preloadAsset(source)
    // preloadAsset returns a fallback URL as soon as its local probe starts.
    if (url !== source) await preloadAsset(url)
    if (isAssetProbedReady(url)) resolvedVfxUrls.set(frame, url)
    return url
  } catch {
    // Let the rendered image try normally. Never cache an unsuccessful probe.
    return resolvedVfxUrl(frame)
  } finally {
    const next = waiting.shift()
    if (next) next()
    else active--
  }
}

export function ensureVfxReady(code: string): Promise<string> {
  const frame = frameCode(code)
  if (isVfxReady(frame)) return Promise.resolve(resolvedVfxUrl(frame))
  const existing = pending.get(frame)
  if (existing) return existing
  const result = loadFrame(frame).finally(() => pending.delete(frame))
  pending.set(frame, result)
  return result
}

export async function preloadVfx(codes: Iterable<string>, concurrency = limit): Promise<void> {
  const frames = new Set(Array.from(codes, frameCode))
  const queue = frames.values()
  const count = Math.min(frames.size, limit, Math.max(1, Math.floor(concurrency) || 1))
  async function worker() {
    for (const frame of queue) await ensureVfxReady(frame)
  }
  await Promise.all(Array.from({ length: count }, worker))
}
