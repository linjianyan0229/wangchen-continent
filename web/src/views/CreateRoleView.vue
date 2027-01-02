<script setup lang="ts">
import { actorPortraitPath } from '../utils/assets'
import { useSceneBackground } from '../composables/useSceneBackground'
import { assetUrl } from '../utils/assets'
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '../api'
import { useAuthStore, usePlayerStore } from '../stores/game'
import type { Player } from '../types'
import PixelPanel from '../components/pixel/PixelPanel.vue'
import PixelButton from '../components/pixel/PixelButton.vue'
import HardcoreNotice from '../components/HardcoreNotice.vue'
const playerStore = usePlayerStore(), router = useRouter(), auth = useAuthStore()
const avatars = [{ code: 'actor_cultivator_cyan', name: '青衫剑修', verse: '仗剑听松风' }, { code: 'actor_cultivator_white', name: '白衣剑修', verse: '清霜照月明' }, { code: 'actor_cultivator_elder', name: '墨袍道长', verse: '一拂拭尘心' }]
const selected = ref(avatars[0].code), daoName = ref(''), busy = ref(false), error = ref('')
async function create() {
  if (busy.value) return; busy.value = true; error.value = ''
  try { playerStore.player = await api<Player>('/player/create', { daoName: daoName.value, avatarCode: selected.value }); await router.push('/idle') }
  catch (e) { error.value = e instanceof Error ? e.message : '结缘未成，请重试。' }
  finally { busy.value = false }
}
async function leave() { await auth.logout().catch(() => {}); await router.push('/login') }
const mountain = useSceneBackground(assetUrl('scenes/灵泉洞府.webp'))
</script>
<template><main class="welcome-page create-page"><div class="welcome-scenery" :style="{ backgroundImage: 'url(' + mountain + ')' }"></div><div class="welcome-shade"></div><PixelPanel class="create-card"><div class="eyebrow">望尘大陆 · 仙缘初定</div><h1>择一身风骨，赴万里山海。</h1><p class="muted">修行从此刻开始。选定形象，留下你的道号。</p><form @submit.prevent="create"><div class="avatar-options"><button v-for="avatar in avatars" :key="avatar.code" type="button" :class="{ chosen: selected === avatar.code }" :aria-pressed="selected === avatar.code" :disabled="busy" @click="selected = avatar.code"><i v-if="selected === avatar.code" class="seal">已择</i><img :src="actorPortraitPath(avatar.code)" :alt="avatar.name" /><strong>{{ avatar.name }}</strong><small>{{ avatar.verse }}</small></button></div>
      <HardcoreNotice :gm="auth.role === 'GM'" />
      <p v-if="error" class="error-text" role="alert">{{ error }}</p>
      <div class="create-actions">
        <label>你的道号<input v-model="daoName" required minlength="2" maxlength="10" autocomplete="off" placeholder="2～10 个字，名留仙册" :disabled="busy" /></label>
        <div><small>灵根将在入门时感应天机，由山门测定</small>
          <PixelButton type="submit" tone="cinnabar" :disabled="busy">{{ busy ? '测定灵根…' : '测灵根 · 踏入仙途' }}</PixelButton></div>
        <button type="button" class="text-button" :disabled="busy" @click="leave">‹ 返回山门</button>
      </div></form></PixelPanel></main></template>
