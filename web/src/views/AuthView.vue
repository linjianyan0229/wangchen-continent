<script setup lang="ts">
import { useSceneBackground } from '../composables/useSceneBackground'
import { assetUrl } from '../utils/assets'
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api'
import { useAuthStore, useGameDataStore } from '../stores/game'
import PixelPanel from '../components/pixel/PixelPanel.vue'
import PixelButton from '../components/pixel/PixelButton.vue'
import HardcoreNotice from '../components/HardcoreNotice.vue'
const router = useRouter(), auth = useAuthStore()
const mode = ref<'login' | 'register'>('login'), username = ref(''), password = ref(''), busy = ref(false), error = ref('')
const route = useRoute()
watch(() => route.query.mode, value => { mode.value = value === 'register' ? 'register' : 'login'; error.value = '' }, { immediate: true })
async function submit() {
  if (busy.value) return
  busy.value = true; error.value = ''
  try {
    if (mode.value === 'register') await api('/auth/register', { username: username.value, password: password.value })
    const result = await auth.login(username.value, password.value)
    if (result.role === 'ADMIN') {
      await router.replace('/admin')
      return
    }
    await useGameDataStore().load()
    await router.push(result.hasPlayer ? '/idle' : '/create-role')
  } catch (e) { error.value = e instanceof Error ? e.message : '叩门未果，请稍后再试。' }
  finally { busy.value = false }
}
const mountain = useSceneBackground(assetUrl('scenes/灵泉洞府.webp'))
</script>
<template>
  <main class="welcome-page" :class="{ 'registration-page': mode === 'register' }">
    <div class="welcome-scenery" :style="{ backgroundImage: 'url(' + mountain + ')' }"></div><div class="welcome-shade"></div>
    <div class="welcome-mark"><span>山海无垠 · 问道有期</span><h1>望尘大陆<i>问道</i></h1><p>一念入山海，千载问长生。</p></div>
    <PixelPanel class="auth-card">
      <div class="eyebrow">v2.0.3 · 水墨山海</div><h2>{{ mode === 'login' ? '道友，别来无恙' : '落名仙册' }}</h2>
      <p class="muted">{{ mode === 'login' ? '执一盏清茶，续一程仙缘。' : '此去山高路远，愿君道心常明。' }}</p>
      <p v-if="route.query.reincarnated === '1'" class="reincarnation-note" role="status">前世道消身陨，旧号已销。当前 IP 已可重开新号，再踏仙途。</p>
      <form @submit.prevent="submit">
        <label>道籍账号<input v-model="username" name="username" autocomplete="username" required minlength="3" maxlength="32" placeholder="3～32 个字符" :disabled="busy" /></label>
        <label>入门密令<input v-model="password" name="password" type="password" :autocomplete="mode === 'login' ? 'current-password' : 'new-password'" required minlength="8" placeholder="至少 8 个字符" :disabled="busy" /></label>
        <p v-if="error" class="error-text" role="alert">{{ error }}</p>
        <HardcoreNotice v-if="mode === 'register'" registration />
        <PixelButton :tone="mode === 'login' ? 'gold' : 'cinnabar'"  type="submit" :disabled="busy">{{ busy ? '山门传讯中…' : mode === 'login' ? '推门入山' : '登记仙籍 · 即刻启程' }} <span>→</span></PixelButton>
      </form>
      <button class="text-button auth-switch" :disabled="busy" @click="mode = mode === 'login' ? 'register' : 'login'; error = ''">{{ mode === 'login' ? '初涉仙途？登记仙籍' : '已有仙籍？返回登录' }}</button>
      <img class="ink-divider" :src="assetUrl('icons/ornament-divider.svg')" alt="" /><div class="auth-footnote">墨玉古卷 · 水墨山海 · 文字修仙</div>
    </PixelPanel>
    <footer class="welcome-footer">望尘大陆　/　同修之章</footer>
  </main>
</template>
<style scoped>
.reincarnation-note { padding: 10px 12px; margin-top: 16px; color: #ead598; border: 1px solid #a18750; font-size: 12px; line-height: 1.9; overflow-wrap: anywhere; }
</style>
