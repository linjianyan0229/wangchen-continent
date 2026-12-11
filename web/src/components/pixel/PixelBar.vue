<script setup lang="ts">
import { computed } from 'vue'
const props = withDefaults(defineProps<{ value: number; max: number; label: string; kind: 'hp' | 'mp' | 'exp'; mode?: 'smooth' | 'segmented' }>(), { mode: 'smooth' })
const maximum = computed(() => Math.max(0, Number.isFinite(props.max) ? props.max : 0))
const current = computed(() => Math.min(maximum.value, Math.max(0, Number.isFinite(props.value) ? props.value : 0)))
const percent = computed(() => maximum.value ? current.value / maximum.value * 100 : 0)
</script>
<template><div class="bar-row"><span>{{ label }}</span><div class="pixel-bar" :class="[kind, 'bar-' + mode]" role="progressbar" :aria-label="label" :aria-valuenow="current" :aria-valuemax="maximum" :aria-valuemin="0" :aria-valuetext="`${value} / ${max}`"><div :style="{ width: percent + '%' }"></div><small>{{ value }} / {{ max }}</small></div></div></template>
