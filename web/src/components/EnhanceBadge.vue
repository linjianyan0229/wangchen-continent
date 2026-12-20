<script setup lang="ts">
defineProps<{ level?: number }>()
</script>
<template>
  <span v-if="level" class="enhance-mark" :class="{ gold: level >= 3, divine: level === 9 }">+{{ level }}</span>
</template>
<style scoped>
.enhance-mark { position:absolute; top:-3px; right:-4px; padding:1px 4px; line-height:1.2; color:#dcffec; background:#16483e; font:bold 12px monospace; border:1px solid #81a08b; pointer-events:none }
.gold { color:#ffdf85; background:#472817; border-color:#e7ba58 }
.divine { background:#9c4222; color:white }
:global(:has(> .enhance-mark)) { position:relative }
:global(:has(> .enhance-mark.divine)) { box-shadow:0 0 9px #ffba44, inset 0 0 5px #ffba44; outline:2px solid #ffda83 }
</style>
