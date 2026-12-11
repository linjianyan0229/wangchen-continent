<script setup lang="ts">withDefaults(defineProps<{ variant?: 'jade' | 'scroll' | 'danger' }>(), { variant: 'jade' })</script>
<template><section class="pixel-panel" :class="`panel-${variant}`"><span v-for="corner in ['top-left', 'top-right', 'bottom-left', 'bottom-right']" :key="corner" class="corner" :class="corner" aria-hidden="true"></span><slot /></section></template>
