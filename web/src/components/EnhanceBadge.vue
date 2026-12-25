<script setup lang="ts">
defineProps<{ level?: number }>()
</script>
<template>
  <span v-if="level" class="enhance-mark" :class="{ gold: level >= 3, divine: level === 9, celestial: level >= 10 }">+{{ level }}</span>
</template>
<style scoped>
.enhance-mark { position:absolute; top:-3px; right:-4px; padding:1px 4px; line-height:1.2; color:#dcffec; background:#16483e; font:bold 12px monospace; border:1px solid #81a08b; pointer-events:none }
.gold { color:#ffdf85; background:#472817; border-color:#e7ba58 }
.divine { background:#9c4222; color:white }
.celestial { color:#fff3ac; border-color:#ffdf83; background:linear-gradient(115deg,#08423a 30%,#357661 44%,#806632 50%,#357661 56%,#08423a 70%) 0 0/300% 100%; text-shadow:0 1px #14291b }
@media (prefers-reduced-motion:no-preference) {
  .celestial { animation:jade-gold 3s ease-in-out infinite }
}
@keyframes jade-gold { 0%,25% { background-position:100% 0 } 75%,100% { background-position:0 0 } }
:global(:has(> .enhance-mark)) { position:relative }
:global(:has(> .enhance-mark.divine)) { box-shadow:0 0 9px #ffba44, inset 0 0 5px #ffba44; outline:2px solid #ffda83 }
:global(:has(> .enhance-mark.celestial)) { box-shadow:0 0 9px #71edc4, inset 0 0 6px #f8d574; outline:2px solid #ffda83 }
</style>
