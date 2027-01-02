import { ref, toValue, watch, type MaybeRefOrGetter } from 'vue'
import { availableAssetUrl } from '../utils/assets'
import { preloadAsset } from '../utils/assetFallback'
import { CDN_TO_LOCAL_KEY } from '../utils/cdnAssets'

/** CSS backgrounds and video posters cannot report failures through an img element. */
export function useSceneBackground(source: MaybeRefOrGetter<string>, options: { keepPrevious?: boolean } = {}) {
  const resolved = ref('')
  watch(() => availableAssetUrl(toValue(source)), async (url, _, onCleanup) => {
    const defer = options.keepPrevious && resolved.value && url
    if (!defer) resolved.value = url
    if (!defer && !CDN_TO_LOCAL_KEY.has(url)) return

    let current = true
    onCleanup(() => { current = false })
    const loaded = await preloadAsset(url)
    // The fallback starts a second probe. Keep the old landscape until it too is decoded.
    if (current && defer && loaded !== url) await preloadAsset(loaded)
    if (current) resolved.value = loaded
  }, { immediate: true })
  return resolved
}
