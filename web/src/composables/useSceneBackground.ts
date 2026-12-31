import { ref, toValue, watchEffect, type MaybeRefOrGetter } from 'vue'
import { availableAssetUrl } from '../utils/assets'
import { preloadAsset } from '../utils/assetFallback'
import { CDN_TO_LOCAL_KEY } from '../utils/cdnAssets'

/** CSS backgrounds and video posters cannot report failures through an img element. */
export function useSceneBackground(source: MaybeRefOrGetter<string>) {
  const resolved = ref('')
  watchEffect(onCleanup => {
    const url = availableAssetUrl(toValue(source))
    resolved.value = url
    if (!CDN_TO_LOCAL_KEY.has(url)) return

    let current = true
    onCleanup(() => { current = false })
    void preloadAsset(url).then(loaded => { if (current) resolved.value = loaded })
  })
  return resolved
}
