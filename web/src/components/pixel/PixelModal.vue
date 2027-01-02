<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { assetUrl } from '../../utils/assets'
import { useSceneBackground } from '../../composables/useSceneBackground'
import PixelPanel from './PixelPanel.vue'
const props = defineProps<{ title: string; dismissible?: boolean; scene?: string }>()
const sceneUrl = useSceneBackground(() => props.scene ? assetUrl('scenes/' + props.scene + '.webp') : '')
const emit = defineEmits<{ close: [] }>()
const dialog = ref<HTMLElement>()
let previous: HTMLElement | null = null
function isTop() {
  const dialogs = document.querySelectorAll('.modal-wrap')
  return dialogs.item(dialogs.length - 1) === dialog.value
}
function key(event: KeyboardEvent) {
  if (!isTop() || event.defaultPrevented) return
  if (event.key === 'Escape') {
    event.preventDefault(); event.stopPropagation()
    if (props.dismissible) emit('close')
  }
  if (event.key !== 'Tab') return
  const nodes = Array.from(dialog.value?.querySelectorAll<HTMLElement>('button:not(:disabled),select:not(:disabled),input:not(:disabled),textarea:not(:disabled),a[href],[tabindex="0"]') ?? [])
    .filter(node => node.getClientRects().length > 0)
  const first = nodes[0], last = nodes.at(-1)
  if (!first || !last) { event.preventDefault(); dialog.value?.focus(); return }
  if (event.shiftKey && (document.activeElement === first || document.activeElement === dialog.value)) { event.preventDefault(); last.focus() }
  else if (!event.shiftKey && (document.activeElement === last || document.activeElement === dialog.value)) { event.preventDefault(); first.focus() }
}
function retainFocus(event: FocusEvent) {
  if (isTop() && event.target instanceof Node && !dialog.value?.contains(event.target)) dialog.value?.focus()
}
onMounted(() => {
  previous = document.activeElement instanceof HTMLElement ? document.activeElement : null
  dialog.value?.focus()
  document.addEventListener('keydown', key)
  document.addEventListener('focusin', retainFocus)
})
onBeforeUnmount(() => {
  document.removeEventListener('keydown', key)
  document.removeEventListener('focusin', retainFocus)
  if (previous?.isConnected) previous.focus()
})
</script>
<template>
  <Teleport to="body">
    <div class="modal-backdrop" :class="{ 'scene-modal': scene }"
      :style="sceneUrl ? { backgroundImage: 'linear-gradient(#070b0e75,#070b0eaa),url(' + sceneUrl + ')' } : undefined"
      @click.self="dismissible && emit('close')">
      <div ref="dialog" role="dialog" aria-modal="true" :aria-label="title" tabindex="-1" class="modal-wrap">
        <PixelPanel variant="scroll">
          <div class="modal-heading">
            <h2>{{ title }}</h2>
            <button v-if="dismissible" aria-label="关闭" @click="emit('close')">✕</button>
            <img class="ink-divider" :src="assetUrl('icons/ornament-divider.svg')" alt="" />
          </div>
          <slot />
        </PixelPanel>
      </div>
    </div>
  </Teleport>
</template>
