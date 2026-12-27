<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../stores/game'
import { leavePlatform, takeLaunch } from '../services/authSession'
import PixelPanel from '../components/pixel/PixelPanel.vue'

const router = useRouter(), auth = useAuthStore()
const error = ref('')
const standalone = window.self === window.top
function openLocal() {
  leavePlatform()
  window.location.replace('/login')
}
onMounted(async () => {
  const launch = takeLaunch()
  if (!launch) {
    error.value = '请从游戏中心重新启动《望尘大陆》，获取新的入山凭证。'
    return
  }
  try {
    const result = await auth.loginPlatform(launch)
    await router.replace(result.hasPlayer ? '/idle' : '/create-role')
  } catch (failure) {
    error.value = failure instanceof Error ? failure.message : '登录失败，请从游戏中心重新启动。'
  }
})
</script>

<template>
  <main class="welcome-page">
    <div class="welcome-scenery"></div><div class="welcome-shade"></div>
    <PixelPanel class="auth-card" aria-live="polite">
      <div class="eyebrow">望尘大陆 · 游戏中心</div>
      <h2>{{ error ? '尚未进入山门' : '正在核对入山凭证…' }}</h2>
      <p v-if="error" class="error-text" role="alert">{{ error }}</p>
      <button v-if="error && standalone" type="button" class="text-button" @click="openLocal">返回独立游戏入口</button>
    </PixelPanel>
  </main>
</template>
