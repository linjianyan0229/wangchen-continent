<script setup lang="ts">
import { ref } from 'vue'
import { api } from '../api'
import { useAuthStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import type { MessageResult } from '../types'
import PixelModal from './pixel/PixelModal.vue'
import PixelButton from './pixel/PixelButton.vue'

const emit = defineEmits<{ close: [] }>()
const auth = useAuthStore(), data = useGameDataStore(), store = usePlayerStore()
const { busy, error, notice, run } = usePlayerAction()
const playerId = ref<string | number>(String(store.player?.id ?? '')), exp = ref<string | number>(''), spiritStones = ref<string | number>(''), stamina = ref<string | number>(''), itemCode = ref(''), quantity = ref<string | number>('1')
const inspectedRealm = ref(store.player?.realmCode)
const reloadVersion = ref('')
const sectName = ref(''), sectTitle = ref('')
async function setSect() {
  if (auth.role !== 'GM') return
  await run(async () => {
    const name = sectName.value.trim(), title = sectTitle.value.trim()
    if ([...name].length > 16 || [...title].length > 12) throw new Error('宗门最多 16 字，身份最多 12 字。')
    await api('/gm/player-sect', { playerId: integer(playerId.value, '角色编号', 1), sectName: name, sectTitle: title })
    notice.value = '宗门与身份已更新，留空字段已恢复默认散修身份。'
    await store.refresh()
  })
}
function integer(value: string | number, label: string, min = 0) {
  if (!/^[0-9]+$/.test(String(value).trim())) throw new Error(`${label}须填写整数。`)
  const number = Number(value)
  if (!Number.isSafeInteger(number) || number < min) throw new Error(`${label}须为不小于 ${min} 的有效整数。`)
  return number
}
async function grant() {
  if (auth.role !== 'GM') return
  await run(async () => {
    const payload: { playerId: number; exp?: number; spiritStones?: number; stamina?: number; itemCode?: string; quantity?: number } = { playerId: integer(playerId.value, '角色编号', 1) }
    if (String(exp.value).trim()) payload.exp = integer(exp.value, '修为')
    if (String(spiritStones.value).trim()) payload.spiritStones = integer(spiritStones.value, '灵石')
    if (String(stamina.value).trim()) payload.stamina = integer(stamina.value, '精力')
    if (itemCode.value) { payload.itemCode = itemCode.value; payload.quantity = integer(quantity.value, '物品数量', 1) }
    if (!payload.exp && !payload.spiritStones && !payload.stamina && !payload.itemCode) throw new Error('请至少填写一项大于零的赠予。')
    const result = await api<MessageResult>('/gm/grant', payload)
    notice.value = result?.message ?? '赠予已送达。'
    await store.refresh()
  })
}
async function reload() {
  if (auth.role !== 'GM') return
  await run(async () => {
    const result = await api<{ versionHash: string }>('/gm/reload', {})
    reloadVersion.value = result.versionHash
    await data.load(true); await store.refresh()
    notice.value = '典籍已重载，当前配置与角色已更新。'
  })
}
</script>

<template>
  <PixelModal v-if="auth.role === 'GM'" title="天机阁 · GM 调试" :dismissible="!busy" @close="emit('close')">
    <label class="gm-reference">境界查阅 · 仅供参考
      <select v-model="inspectedRealm" aria-label="查阅境界">
        <option v-for="realm in data.bundle?.realms" :key="realm.code" :value="realm.code">
          第 {{ realm.order }} 阶 · {{ realm.name }}{{ realm.tribulation ? ' · ' + realm.tribulation.name : '' }}
        </option>
      </select>
    </label>
    <form class="gm-form" @submit.prevent="grant">
      <label class="gm-target">目标角色编号<input v-model="playerId" type="number" min="1" step="1" required :disabled="busy" /></label>
      <div class="gm-resource-grid"><label>修为<input v-model="exp" type="number" min="0" step="1" placeholder="留空不赠予" :disabled="busy" /></label><label>灵石<input v-model="spiritStones" type="number" min="0" step="1" placeholder="留空不赠予" :disabled="busy" /></label><label>精力<input v-model="stamina" type="number" min="0" step="1" placeholder="留空不赠予" :disabled="busy" /></label></div>
      <div class="gm-item-grid"><label>赠予物品<select v-model="itemCode" :disabled="busy"><option value="">不赠予物品</option><option v-for="item in data.bundle?.items ?? []" :key="item.code" :value="item.code">{{ item.name || item.code }}</option></select></label><label>数量<input v-model="quantity" type="number" min="1" step="1" :disabled="busy || !itemCode" /></label></div>
      <div class="dialog-actions"><PixelButton tone="gold" type="submit" :disabled="busy">{{ busy ? '天机运转…' : '确认赠予' }}</PixelButton></div>
    </form>
    <form class="gm-reload gm-form" @submit.prevent="setSect"><h3>宗门与身份</h3><p>使用上方目标角色编号；宗门或身份留空分别重置为「散修」「无门无派」。</p><label>宗门（最多 16 字）<input v-model="sectName" maxlength="16" placeholder="留空恢复散修" :disabled="busy" /></label><label>身份（最多 12 字）<input v-model="sectTitle" maxlength="12" placeholder="留空恢复无门无派" :disabled="busy" /></label><PixelButton type="submit" :disabled="busy">设定宗门身份</PixelButton></form>
    <section class="gm-reload"><h3>重载修行典籍</h3><p>更新境界、地区、物品与功法配置。</p><PixelButton :disabled="busy" @click="reload">重载配置</PixelButton><small v-if="reloadVersion">典籍版本 {{ reloadVersion }}</small></section>
    <p v-if="notice" class="dialog-notice" role="status">{{ notice }}</p><p v-if="error" class="error-text" role="alert">{{ error }}</p>
  </PixelModal>
</template>
