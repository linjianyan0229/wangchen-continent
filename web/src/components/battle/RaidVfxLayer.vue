<script setup lang="ts">
export interface RaidFrame {
  id: string
  frame: string
  ally: boolean
  delay: string
  url: string
  loaded: boolean
}

defineProps<{ frames: RaidFrame[]; intro: boolean; reduced: boolean }>()
defineEmits<{ load: [event: Event, frame: RaidFrame]; error: [event: Event, frame: RaidFrame]; end: [frame: RaidFrame] }>()
</script>

<template>
  <div class="effects" :class="{ reduced }" aria-hidden="true">
    <template v-for="fx in frames" :key="fx.id">
      <img v-if="fx.url" :class="{ ally: fx.ally, play: fx.loaded && !intro }"
        :style="{ '--fx-delay': fx.delay }" :src="fx.url" alt=""
        @load="$emit('load', $event, fx)" @error="$emit('error', $event, fx)" @animationend="$emit('end', fx)" />
    </template>
  </div>
</template>

<style scoped>
.effects { pointer-events: none; position: absolute; inset: 0; mix-blend-mode: screen; }
.effects img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: contain; opacity: 0; }
.effects img.play { animation: flash .65s ease-out var(--fx-delay) both; }
@keyframes flash { 0%, 100% { opacity: 0; } 35% { opacity: 1; } }
@keyframes vfx-static { 0%, 100% { opacity: 0; } 12%, 80% { opacity: .95; } }
/* The global motion reset disables animations. Keep this opacity-only cue and
   its animationend so the frame is released even in reduced mode. */
.effects.reduced img.play { animation: vfx-static .55s linear var(--fx-delay) both !important; }
@media (prefers-reduced-motion: reduce) {
  .effects img.play { animation: vfx-static .55s linear var(--fx-delay) both !important; }
}
</style>
