<script setup lang="ts">
import { ref, watch } from 'vue'
import { sceneVideoEnabled } from '../../composables/usePreferences'
import { useSceneBackground } from '../../composables/useSceneBackground'
const props = withDefaults(defineProps<{ poster: string; videoBase?: string; loop?: boolean }>(), { loop: true })
const resolvedPoster = useSceneBackground(() => props.poster)
const failed = ref(false)
watch([() => props.videoBase, sceneVideoEnabled], () => { failed.value = false })
</script>

<template>
  <video v-if="sceneVideoEnabled && videoBase && !failed" :key="videoBase" aria-hidden="true"
    autoplay muted playsinline :loop="loop" :poster="resolvedPoster" preload="metadata" @error="failed = true">
    <source :src="videoBase + '.webm'" type="video/webm" />
    <source :src="videoBase + '.mp4'" type="video/mp4" @error="failed = true" />
  </video>
  <img v-else :src="resolvedPoster" alt="" />
</template>

<style scoped>
video, img { display: block; width: 100%; height: 100%; object-fit: cover; image-rendering: pixelated; }
</style>
