<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { assetUrl, videoAsset } from '../utils/assets'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { sceneVideoEnabled } from '../composables/usePreferences'
import { hasPlayerDied } from '../services/playerDeath'
import type { Player, TribulationResult, TribulationSession } from '../types'
import PixelModal from './pixel/PixelModal.vue'
import PixelButton from './pixel/PixelButton.vue'

const store = usePlayerStore(), data = useGameDataStore(), journal = useExploreStore()
const { busy, error, run } = usePlayerAction()
const active = computed(() => store.player?.activeTribulation)
const visible = ref(false), message = ref(''), confirmedAbort = ref(false), healId = ref<number>()
const needsSync = ref(false), locked = computed(() => busy.value || needsSync.value)
const healing = computed(() => {
  const player = store.player
  if (!player) return []
  return player.items.filter(item => {
    if (item.status !== 'BAG' || item.quantity <= 0) return false
    const config = data.bundle?.items.find(c => c.code === item.itemCode)
    if (!config || (config.requiredRealmOrder ?? 1) > player.realmOrder) return false
    return (config.useEffect?.type === 'HEAL' && player.hp < player.maxHp)
      || (config.useEffect?.type === 'RESTORE_MP' && player.mp < player.maxMp)
  })
})
const name = (code: string) => data.bundle?.items.find(i => i.code === code)?.name ?? code
const stock = (code: string) => store.player?.items.filter(i => i.status === 'BAG' && i.itemCode === code).reduce((n, i) => n + i.quantity, 0) ?? 0
const talismans = computed(() => stock('item_lightning_talisman'))
const dolls = computed(() => stock('item_substitute_doll'))
const film = ref<'tribulation-lightning' | 'breakthrough-ascend'>(), playId = ref(0)
let effectTimer: ReturnType<typeof setTimeout> | undefined
let disposed = false, requestSerial = 0
function stopFilm() {
  clearTimeout(effectTimer)
  film.value = undefined
}
function strike(success: boolean) {
  stopFilm()
  if (!sceneVideoEnabled.value) return
  playId.value++
  film.value = 'tribulation-lightning'
  effectTimer = setTimeout(() => {
    if (!success) return stopFilm()
    film.value = 'breakthrough-ascend'
    effectTimer = setTimeout(stopFilm, 3000)
  }, success ? 1500 : 3500)
}
watch(sceneVideoEnabled, enabled => { if (!enabled) stopFilm() })
watch(healing, rows => { if (!rows.some(i => i.id === healId.value)) healId.value = rows[0]?.id }, { immediate: true })
watch(() => active.value?.id, (id, previous) => {
  requestSerial++
  confirmedAbort.value = false
  if (id) {
    stopFilm()
    visible.value = true
    message.value = error.value = ''
    needsSync.value = false
    void restore()
  } else if (previous && !busy.value && !hasPlayerDied()) {
    visible.value = true
    message.value = '天劫已结束，请查看最新境界与气血。'
  }
}, { immediate: true, flush: 'sync' })

// Ignore a poll that raced a click, a newer poll or a different tab's turn.
async function restore() {
  const session = active.value
  if (!session || busy.value || hasPlayerDied()) return
  const serial = ++requestSerial
  const current = () => !disposed && serial === requestSerial && !busy.value && !hasPlayerDied()
    && active.value?.id === session.id && active.value.revision === session.revision
  try {
    const state = await api<TribulationResult>('/v1/player/tribulation/current')
    if (!current()) return
    if (state.active?.id === session.id && state.active.revision <= session.revision && !needsSync.value) return
    const player = await api<Player>('/player/me')
    if (!current()) return
    store.player = player
    needsSync.value = false
    confirmedAbort.value = false
    error.value = ''
    if (!player.activeTribulation) {
      message.value = state.message ?? settlement(session, player)
      journal.log(message.value)
      visible.value = true
    } else message.value = '已同步最新渡劫进度。'
  } catch { /* A failed poll is retried on the next interval. */ }
}
function settlement(session: TribulationSession, player: Player) {
  if (player.realmOrder > session.fromRealmOrder) return '天劫功成，境界已提升。'
  return Date.now() >= Date.parse(session.expiresAt) ? '天劫超时，已自动散功。' : '天劫已结束，已同步境界与气血。'
}
const restoreTimer = setInterval(restore, 15000)
async function syncPlayer() {
  await store.refresh()
  needsSync.value = false
}
async function act(actionType: 'ENDURE' | 'TALISMAN' | 'HEAL' | 'ABORT') {
  const session = active.value
  if (!session || locked.value || (actionType === 'HEAL' && !healId.value)) return
  requestSerial++
  await run(async () => {
    const result = await api<TribulationResult>('/v1/player/tribulation/action', {
      actionType, sessionId: session.id, revision: session.revision,
      ...(actionType === 'HEAL' ? { itemId: healId.value } : {}),
    })
    if (disposed || result.accountDeleted || !store.player || hasPlayerDied()) return
    if (active.value?.id !== session.id || active.value.revision !== session.revision) return
    message.value = result.message ?? ''
    if (message.value) journal.log(message.value)
    confirmedAbort.value = false
    if (['ENDURE', 'TALISMAN'].includes(actionType) && result.outcome !== 'EXPIRED') strike(result.outcome === 'SUCCESS')
    else stopFilm()
    store.player.activeTribulation = result.active
    needsSync.value = true
    await syncPlayer()
  })
  if (error.value && !needsSync.value) void restore()
}
onBeforeUnmount(() => { disposed = true; stopFilm(); clearInterval(restoreTimer) })
</script>

<template>
  <button v-if="active && !visible" class="tribulation-resume" @click="visible = true; restore()">天劫进行中 · 继续应劫</button>
  <PixelModal scene="天劫雷台" v-if="visible && !hasPlayerDied()" :title="active?.name ?? '天劫结算'" :dismissible="!busy" @close="visible = false; confirmedAbort = false">
    <section class="tribulation-panel">
      <template v-if="active">
        <div class="tribulation-heading">
          <img :src="assetUrl('icons/天劫雷云.png')" width="58" height="58" alt="" />
          <div><h3>已渡 {{ active.wave }} / {{ active.totalWaves }} 道天雷</h3><p>护盾 {{ active.shield }} · 避雷丹减伤 {{ Math.round(active.wardResistance * 100) }}%</p></div>
        </div>
        <div class="tribulation-vitals"><span>气血 {{ store.player?.hp }} / {{ store.player?.maxHp }}</span><span>灵力 {{ store.player?.mp }} / {{ store.player?.maxMp }}</span></div>
        <p v-if="active.fromRealmOrder === 4" class="tribulation-warning">筑基小雷劫可保命。若气血归零，将损失突破所需修为的 15%。</p>
        <p v-else-if="dolls" class="tribulation-warning">遇到致命雷击时，自动消耗 1 个替劫灵偶，保留 15% 气血并退出天劫。</p>
        <p v-else class="tribulation-warning lethal" role="alert"><strong>无替劫灵偶，致命雷击将永久删除账号！</strong>可随时散功保命。</p>
        <p class="detail-muted">天劫限时 15 分钟，超时自动散功。刷新或重新登录可继续应劫。</p>
        <div class="tribulation-actions">
          <PixelButton tone="gold" :disabled="locked || confirmedAbort" @click="act('ENDURE')">真元硬抗 · 减伤 {{ (store.player?.mp ?? 0) >= Math.max(1, Math.ceil((store.player?.maxMp ?? 0) / 10)) ? '30%' : '10%' }}</PixelButton>
          <PixelButton :disabled="locked || confirmedAbort || active.talismanUsed >= 3 || !talismans" @click="act('TALISMAN')">引雷符 · 减伤 60%（{{ active.talismanUsed }}/3）</PixelButton>
        </div>
        <div class="tribulation-heal">
          <select v-model="healId" aria-label="续命丹药" :disabled="locked || confirmedAbort || !healing.length || active.healUsed >= 3">
            <option v-if="!healing.length" :value="undefined">{{ store.player?.hp === store.player?.maxHp && store.player?.mp === store.player?.maxMp ? '气血灵力已满' : '暂无可用丹药' }}</option>
            <option v-for="item in healing" :key="item.id" :value="item.id">{{ name(item.itemCode) }} ×{{ item.quantity }}</option>
          </select>
          <PixelButton :disabled="locked || confirmedAbort || !healId || active.healUsed >= 3" @click="act('HEAL')">服丹（{{ active.healUsed }}/3）</PixelButton>
        </div>
        <p class="detail-muted">服丹不推进波次。引雷符 {{ talismans }} 张 · 替劫灵偶 {{ dolls }} 个</p>
        <PixelButton v-if="!confirmedAbort" :disabled="locked" @click="confirmedAbort = true"><img :src="assetUrl('icons/散功避劫符印.png')" width="24" height="24" alt="" /> 散功避劫 · 必定保命</PixelButton>
        <div v-else class="tribulation-warning">
          <p>散功后保留 20% 气血，按当前境界失败比例损失修为。</p>
          <div class="dialog-actions"><PixelButton :disabled="locked" @click="act('ABORT')">确认散功</PixelButton><PixelButton :disabled="busy" @click="confirmedAbort = false">继续应劫</PixelButton></div>
        </div>
      </template>
      <p v-if="message" role="status">{{ message }}</p>
      <p v-if="error" class="error-text" role="alert">{{ error }}</p>
      <PixelButton v-if="needsSync && !busy" @click="run(syncPlayer)">重新同步角色</PixelButton>
      <PixelButton v-else-if="!active" :disabled="busy" @click="visible = false">重整道心</PixelButton>
    </section>
  </PixelModal>
  <Teleport to="body">
    <video v-if="film && sceneVideoEnabled" :key="`${film}-${playId}`" class="tribulation-film" autoplay muted playsinline aria-hidden="true" @error="stopFilm">
      <source :src="videoAsset('fx-' + film, 'webm')" type="video/webm" />
      <source :src="videoAsset('fx-' + film, 'mp4')" type="video/mp4" />
    </video>
  </Teleport>
</template>

<style scoped>
.tribulation-panel { display:grid; gap:12px; min-width:0; color:var(--text-primary); }
.tribulation-panel p { margin:0; line-height:1.7; }
.tribulation-panel .detail-muted { color:var(--text-primary); }
.tribulation-heading { display:flex; align-items:center; gap:12px; }
.tribulation-heading h3 { margin:0 0 6px; color:var(--gold-bright); }
.tribulation-vitals,.tribulation-actions { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:8px; }
.tribulation-vitals { color:var(--text-primary); font-weight:bold; }
.tribulation-warning { padding:10px 12px; border:1px solid #96622c; color:var(--gold-bright); background:#172127de; }
.tribulation-warning.lethal { color:#ffb7a6; background:#172127de; border:2px solid #9b3023; }
.lethal strong { display:block; }
.tribulation-warning .dialog-actions { margin:10px 0 0; gap:10px; }
.tribulation-heal { display:flex; gap:8px; }
.tribulation-heal select { flex:1; min-width:0; padding:6px; background:#172127de; color:var(--text-primary); border:1px solid #9c8659; }
.tribulation-film { position:fixed; inset:0; width:100%; height:100%; object-fit:cover; z-index:180; pointer-events:none; mix-blend-mode:screen; }
.tribulation-resume { position:fixed; bottom:80px; right:12px; z-index:90; background:#352043; color:#ffcf66; border:2px solid #c988ff; padding:12px; }
.tribulation-panel button { white-space:normal; min-width:0; min-height:44px; }
.tribulation-panel img { vertical-align:middle; }
@media(max-width:480px) { .tribulation-actions { grid-template-columns:1fr; } .tribulation-vitals { font-size:12px; } }
</style>
