<script setup lang="ts">withDefaults(defineProps<{ tone?: 'jade' | 'gold' | 'cinnabar'; disabled?: boolean }>(), { tone: 'jade', disabled: false })</script>
<template><button class="pixel-button" :class="`button-${tone}`" :disabled="disabled"><slot /></button></template>
