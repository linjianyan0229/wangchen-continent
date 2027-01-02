<script setup lang="ts">
import { assetUrl } from '../../utils/assets'
withDefaults(defineProps<{ variant?: 'jade' | 'scroll' | 'danger' }>(), { variant: 'jade' })
</script>
<template>
  <section class="pixel-panel" :class="`panel-${variant}`">
    <img v-for="corner in ['top-left', 'top-right', 'bottom-left', 'bottom-right']" :key="corner"
      :src="assetUrl('icons/ornament-corner-fret.svg')" alt="" class="corner" :class="corner" aria-hidden="true" />
    <slot />
  </section>
</template>
