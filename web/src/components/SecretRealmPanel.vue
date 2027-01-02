<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { actorPortraitPath, allVfxCodes, assetUrl } from '../utils/assets'
import { preloadAsset } from '../utils/assetFallback'
import { isVfxReady, preloadVfx } from '../utils/vfxPreload'
import { collectRaidVfxCodes } from './battle/battleChoreography'
import { useRoute } from 'vue-router'
import { api } from '../api'
import { useRaidStore } from '../stores/raid'
import { useChatStore } from '../stores/chat'
import { useGameDataStore, usePlayerStore } from '../stores/game'
import { useActiveBattle } from '../composables/useActiveBattle'
import { useSceneBackground } from '../composables/useSceneBackground'
import { savingData } from '../composables/usePreferences'
import { roots } from '../utils/spiritRoots'
import type { Raid, RaidLog, Team } from '../types/raid'
import PixelModal from './pixel/PixelModal.vue'
import PixelPanel from './pixel/PixelPanel.vue'

const store = useRaidStore(),
  player = usePlayerStore(),
  data = useGameDataStore(),
  chat = useChatStore()
const { inActiveBattle } = useActiveBattle()
const selected = ref(String(useRoute().query.region ?? '')),
  all = ref(false),
  logs = ref<RaidLog[]>([])
const modal = ref(''),
  title = ref('结伴破阵，共觅仙缘'),
  code = ref(''),
  passcode = ref(''),
  size = ref(4),
  message = ref('')
const regions = computed(() => data.bundle?.regions.filter((r) => r.type === 'SECRET_REALM') ?? [])
const team = computed(() => store.team)
const region = computed(
  () => regions.value.find((r) => r.code === (team.value?.regionCode ?? selected.value)) ?? regions.value[0],
)
const gateScene = useSceneBackground(() => region.value ? assetUrl(region.value.background) : '')
const boss = computed(() => data.bundle?.bosses.find((b) => b.regionCode === region.value?.code))
const item = (code?: string) => data.bundle?.items.find((i) => i.code === code)
const realm = (order: number) => data.bundle?.realms.find((r) => r.order === order)?.name
const progress = (code: string) => store.lobby.progress.find((p) => p.regionCode === code)
function bagKeyCount(code?: string) {
  return (player.player?.items ?? []).reduce(
    (total, i) => (i.status === 'BAG' && i.itemCode === code ? total + i.quantity : total),
    0,
  )
}
const member = (id: number) => team.value?.members.find((m) => m.playerId === id)
const leader = computed(() => team.value?.leaderPlayerId === player.player?.id)
const self = computed(() => member(player.player!.id))
const locked = computed(() => inActiveBattle.value || !!player.player?.activeTribulation)
const candidates = computed(() =>
  chat.online.players.filter((p) => !member(p.playerId) && p.realmOrder >= region.value.requiredRealmOrder),
)
const rooms = computed(() => store.lobby.teams.filter((t) => all.value || t.regionCode === region.value.code))
const payer = computed(() => team.value && member(team.value.keyBearerPlayerId))
const ready = computed(
  () =>
    !!payer.value?.keyCount &&
    team.value!.members.length >= 2 &&
    team.value!.members.every((m) => m.ready && m.hp && !m.busy && m.stamina >= 5),
)
function show(kind: string, room?: Team) {
  store.error = ''
  message.value = ''
  code.value = room?.teamCode ?? ''
  passcode.value = ''
  modal.value = kind
  if (kind === '邀请在线道友') void chat.loadOnline()
}
async function submit() {
  const submittedModal = modal.value
  const success = await store.run(() =>
    submittedModal === '创建队伍'
      ? api('/team/create', {
          regionCode: region.value.code,
          title: title.value,
          maxMembers: size.value,
          passcode: passcode.value,
        })
      : api('/team/join', { teamCode: code.value, passcode: passcode.value }),
  )
  if (success && modal.value === submittedModal) modal.value = ''
}
async function invite(id: number) {
  if (await store.run(() => api('/team/invite', { targetPlayerId: id }))) {
    modal.value = ''
    message.value = '邀战已送达，三分钟内有效。'
  }
}
async function copyCode() {
  try {
    await navigator.clipboard.writeText(team.value!.teamCode)
    message.value = '房号已复制。'
  } catch {
    message.value = '请手动复制房号 ' + team.value?.teamCode
  }
}
async function start() {
  await store.run(async () => store.acceptRaid(await api<Raid>('/team/start', {})))
}
async function refreshLogs() {
  const path = region.value?.code
  logs.value = []
  if (!path) return
  try {
    const result = await api<RaidLog[]>(`/raid/logs?regionCode=${path}&limit=5`)
    if (region.value.code === path) logs.value = result
  } catch (e) {
    store.error = (e as Error).message
  }
}
watch(
  () => team.value?.members.length,
  () => {
    message.value = ''
  },
)
watch(
  () => team.value?.teamId,
  () => {
    modal.value = ''
    message.value = ''
  },
)
watch(() => [region.value?.code, store.active], refreshLogs, { immediate: true })

const currentBossVfx = computed(() => boss.value?.skills?.map(s => s.vfxCode).filter(Boolean) ?? [])
watch([currentBossVfx, () => team.value?.teamId], ([codes]) => {
  void preloadVfx(codes)
}, { immediate: true })

const campVfx = computed(() => {
  const bosses = savingData.value ? currentBossVfx.value
    : data.bundle?.bosses.flatMap(b => b.skills?.map(s => s.vfxCode) ?? []) ?? []
  const self = player.player
  const actions = self ? [
    ...self.skills.map(s => s.skillCode),
    ...self.items.filter(i => i.status === 'BAG' && i.category === 'ELIXIR' && i.quantity > 0).map(i => i.itemCode),
  ] : []
  return collectRaidVfxCodes(bosses, actions)
})

watch(campVfx, async (core, _, onCleanup) => {
  let cancelled = false
  let cancelIdle: (() => void) | undefined
  onCleanup(() => {
    cancelled = true
    cancelIdle?.()
  })
  await preloadVfx(core, 4)
  if (cancelled || savingData.value) return
  // A local fallback can itself time out while the camp is loading. Give any
  // unfinished core frame one more chance in the idle pass before combat.
  const remaining = allVfxCodes().filter(code => !/^vfx_(?:re)?forge_/.test(code) && !isVfxReady(code))
  // The current scene and portrait already load in the template. Warm other
  // previews after the VFX so large images do not stall the core probes.
  const previews = [
    ...(data.bundle?.bosses ?? []).filter(b => b.code !== boss.value?.code).map(b => b.portrait),
    ...regions.value.filter(r => r.code !== region.value?.code).map(r => r.background),
  ]
  function schedule() {
    if (cancelled || savingData.value || (!remaining.length && !previews.length)) return
    const run = () => {
      if (cancelled || savingData.value) return
      if (remaining.length) void preloadVfx(remaining.splice(0, 4)).then(schedule)
      else void preloadAsset(assetUrl(previews.shift()!)).then(schedule)
    }
    if (typeof window.requestIdleCallback === 'function') {
      const id = window.requestIdleCallback(run)
      cancelIdle = () => window.cancelIdleCallback(id)
    } else {
      const id = window.setTimeout(run, 800)
      cancelIdle = () => window.clearTimeout(id)
    }
  }
  schedule()
}, { immediate: true })

let timer: ReturnType<typeof setInterval>
onMounted(() => {
  void store.refresh()
  timer = setInterval(() => {
    if (!document.hidden && !store.busy && !store.active) void store.refresh()
  }, 12000)
})
onBeforeUnmount(() => clearInterval(timer))
</script>
<template>
  <section v-if="boss && region" class="secret-hall">
    <nav class="trial-tabs" aria-label="试炼类型">
      <RouterLink to="/secret">组队秘境</RouterLink><RouterLink to="/solo-dungeon">单人副本</RouterLink>
    </nav>
    <nav aria-label="选择秘境" class="gates">
      <button
        v-for="r in regions"
        :key="r.code"
        :disabled="!!team && team.regionCode !== r.code"
        :aria-pressed="region.code === r.code"
        @click="selected = r.code"
      >
        <strong>{{ r.name }} <i v-if="progress(r.code)?.cleared" class="seal">已通</i></strong>
        <small>{{ realm(r.requiredRealmOrder) }}</small>
        <span
          ><img :src="assetUrl('icons/' + item(r.teamUnlockRule?.keyItemCode)?.icon)" alt="" />{{
            item(r.teamUnlockRule?.keyItemCode)?.name
          }}
          ×{{ progress(r.code)?.keyCount ?? bagKeyCount(r.teamUnlockRule?.keyItemCode) }}</span
        >
      </button>
    </nav>
    <PixelPanel
      class="gate-banner"
      :class="{ compact: team }"
      :style="{ backgroundImage: 'linear-gradient(105deg, #0c11145c, #0c1114db 52%, #0c1114aa), url(' + JSON.stringify(gateScene) + ')' }"
    >
      <img :key="boss.code" class="guardian" :src="assetUrl(boss.portrait)" alt="" />
      <div>
        <small>{{ boss.title }} · 推荐 {{ realm(boss.recommendedRealmOrder) }}</small>
        <h2>{{ boss.name }}</h2>
        <div class="trial-drops" aria-label="秘境掉率">
          <span v-for="drop in boss.rewards.drops" :key="drop.itemCode">
            <img :src="assetUrl('icons/' + item(drop.itemCode)?.icon)" :title="item(drop.itemCode)?.name" :alt="item(drop.itemCode)?.name" />
            {{ +(drop.chance * 100).toFixed(2) }}%
          </span>
        </div>
      </div>
      <div v-if="store.loaded && !team" class="offers">
        <button
          class="gold"
          :disabled="locked || player.player!.realmOrder < region.requiredRealmOrder"
          @click="show('创建队伍')"
        >
          创建队伍
        </button>
        <button :disabled="locked" @click="show('房号加入')">房号加入</button>
      </div>
      <p>秘境护阵生效 · 2–4 人协同 · 团灭重伤退场不删号</p>
    </PixelPanel>
    <p v-if="!modal && (store.error || message)" role="status" class="notice">{{ store.error || message }}</p>
    <p v-if="!store.loaded" class="empty" role="status"><button v-if="store.error" @click="store.refresh()">重试读取营帐</button><template v-else>正在读取秘境营帐…</template></p>
    <PixelPanel v-else-if="team" class="camp">
      <header>
        <strong>{{ region.name }} · 备战营帐</strong
        ><button @click="copyCode">房号 {{ team.teamCode }} · 复制</button>
      </header>
      <p>{{ team.title }} · 出钥人：{{ payer?.daoName }}（持有 {{ payer?.keyCount }} 枚）</p>
      <div class="party">
        <article v-for="m in team.members" :key="m.playerId">
          <img :src="actorPortraitPath(m.avatarCode)" alt="" />
          <strong>{{ m.playerId === team.leaderPlayerId ? '队长 · ' : '' }}{{ m.daoName }}</strong>
          <small>{{ m.realmName }} · {{ roots[m.spiritRoot] }}灵根</small>
          <span>气血 {{ m.hp }}/{{ m.maxHp }} · 精力 {{ m.stamina }}</span>
          <b :class="{ prepared: m.ready && !m.busy }">{{
            m.busy ? '激战中' : m.ready ? '已准备 ✓' : '整备中'
          }}</b>
          <div v-if="leader && !store.active" class="controls">
            <button
              v-if="team.keyBearerPlayerId !== m.playerId"
              :disabled="!m.keyCount || store.busy"
              @click="store.run(() => api('/team/key-bearer', { playerId: m.playerId }))"
            >
              出钥 ×{{ m.keyCount }}
            </button>
            <button
              v-if="m.playerId !== team.leaderPlayerId"
              :disabled="store.busy"
              @click="store.run(() => api('/team/kick', { targetPlayerId: m.playerId }))"
            >
              移出
            </button>
          </div>
        </article>
        <button
          v-for="k in team.maxMembers - team.members.length"
          :key="'seat' + k"
          class="vacant"
          :disabled="!leader || store.active || store.busy"
          @click="show('邀请在线道友')"
        >
          {{ leader ? '邀请在线道友 +' : '静候道友' }}
        </button>
      </div>
      <footer v-if="!store.active && self">
        <button v-if="leader" class="gold" :disabled="store.busy || !ready || locked" @click="start">
          开启秘境远征（耗 1 钥 · 每人 5 精力）
        </button>
        <button
          v-if="!leader || !self.ready"
          :disabled="store.busy || locked"
          @click="store.run(() => api('/team/ready', { ready: !self?.ready }))"
        >
          {{ self.ready ? '取消准备' : '准备就绪' }}
        </button>
        <button :disabled="store.busy" @click="store.run(() => api('/team/leave', {}))">
          {{ team.members.length <= 2 ? '离开并解散' : '离开队伍' }}
        </button>
      </footer>
      <button v-else-if="store.active" class="gold" @click="store.open = true">返回战阵</button>
      <small>传音已开放【队伍】频道 · 全员准备后方可开启 · 变更持钥人需重新确认</small>
    </PixelPanel>
    <PixelPanel v-else class="camp">
      <div v-for="i in store.lobby.pendingInvites" :key="i.inviteId" class="notice room">
        {{ i.leaderName }} 邀你共赴{{ i.regionName
        }}<button @click="store.respond(i.inviteId, true)">入队共战</button
        ><button @click="store.respond(i.inviteId, false)">婉拒</button>
      </div>
      <header>
        <strong><img :src="assetUrl('icons/hud-recruit.svg')" alt="" /> 招募大厅</strong>
        <button @click="all = !all">{{ all ? '只看' + region.name : '全部秘境' }}</button><button
          @click="store.refresh()"
        >
          刷新
        </button>
      </header>
      <div v-for="r in rooms" :key="r.teamId" class="room">
        <div>
          <strong>{{ r.title }}</strong><br /><small
            >{{ r.teamCode }} · {{ regions.find((v) => v.code === r.regionCode)?.name }} ·
            {{ r.members.find((m) => m.playerId === r.leaderPlayerId)?.daoName }} ·
            {{ r.members.find((m) => m.playerId === r.leaderPlayerId)?.realmName }}</small
          >
        </div>
        <span>{{ r.members.length }}/{{ r.maxMembers }} {{ r.requiresPasscode ? '有暗号' : '' }}</span>
        <button
          :disabled="r.full || store.busy || locked"
          @click="
            r.requiresPasscode ? show('房号加入', r) : store.run(() => api('/team/join', { teamId: r.teamId }))
          "
        >
          {{ r.full ? '已满' : '加入队伍' }}
        </button>
      </div>
      <p v-if="!rooms.length" class="empty">此地暂无招募，创建队伍或凭房号加入道友。</p>
    </PixelPanel>
    <details open>
      <summary>近期破阵录 · {{ region.name }}</summary>
      <p v-for="entry in logs" :key="entry.raidId">
        {{ entry.teamTitle }} · {{ entry.teamSize }} 人 · {{ entry.rounds }} 回合 · 破阵魁首 {{ entry.mvpDaoName }}
      </p>
      <p v-if="!logs.length">尚无人破阵，静候首功。</p>
    </details>
    <PixelModal v-if="modal" :title="modal" dismissible @close="modal = ''">
      <div class="recruit">
        <template v-if="modal === '邀请在线道友'">
          <p v-if="!candidates.length">暂无符合境界要求的在线道友。</p>
          <button v-for="p in candidates" :key="p.playerId" :disabled="store.busy" @click="invite(p.playerId)">
            {{ p.daoName }} · {{ realm(p.realmOrder) }} · 邀战
          </button>
        </template>
        <form v-else @submit.prevent="submit">
          <template v-if="modal === '创建队伍'">
            <label>队伍宣言<input v-model.trim="title" required maxlength="40" /></label>
            <label
              >人数上限<select v-model.number="size">
                <option v-for="num in [2, 3, 4]" :key="num">{{ num }}</option>
              </select></label
            >
          </template>
          <label v-else>六位房号<input v-model.trim="code" required maxlength="6" minlength="6" /></label>
          <label
            >暗号<input
              v-model="passcode"
              inputmode="numeric"
              pattern="[0-9]{4}"
              maxlength="4"
              placeholder="可选 · 四位数字"
          /></label>
          <button :disabled="store.busy">{{ modal === '创建队伍' ? '确认创建' : '加入队伍' }}</button>
        </form>
        <p v-if="store.error" role="alert">{{ store.error }}</p>
      </div>
    </PixelModal>
  </section>
</template>
<style scoped>
.secret-hall {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
  font-size: 13px;
  color: #e7dcb9;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
.gates,
.party {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
}
button,
.recruit button {
  background: #183934;
  border: 1px solid #517267;
  color: #ffe4aa;
  padding: 7px 10px;
  font-size: 12px;
  line-height: 1.5;
  white-space: normal;
  min-width: 0;
}
button:hover:not(:disabled),
button[aria-pressed='true'] {
  border-color: #f5c775;
  background: #305346;
  box-shadow: inset 0 0 0 2px #132920;
}
button:disabled {
  opacity: 0.58;
}
.gates button {
  display: grid;
  justify-items: center;
  gap: 2px;
  padding: 8px 3px;
}
.gates i {
  font: 11px serif;
  background:#172127de;
  padding: 2px;
  color: #ffdeb0;
}
small,
.gates span,
article span {
  font-size: 11px;
  color: #c6cfb4;
}
img {
  image-rendering:auto;
  object-fit: contain;
  vertical-align: middle;
}
.gates span,
header strong {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
}
.gates img {
  width: 23px;
  height: 23px;
}
.gate-banner.compact .guardian {
  height: 102px;
}
.gate-banner.compact {
  padding-block: 9px;
}
.camp > p {
  margin: 5px 0;
}
.camp > small {
  display: block;
}
.camp > footer {
  margin-bottom: 4px;
}
.gate-banner {
  display: grid;
  grid-template-columns: 24% minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px 16px;
  background-size: cover;
  background-position: center;
  padding: 12px 24px;
  text-shadow: 0 2px 3px #000;
}
.guardian {
  width: 100%;
  height: 148px;
  filter: drop-shadow(0 6px 4px #0009);
}
h2 {
  font-size: 21px;
  color: #ffe5a3;
  margin: 4px 0 10px;
}
.prizes,
.room,
header,
footer,
.controls {
  display: flex;
  gap: 6px;
  align-items: center;
  flex-wrap: wrap;
}
.prizes img {
  width: 36px;
  height: 36px;
  background: #0a1c1de0;
  border: 1px solid #a18957;
}
.offers,
.recruit,
.recruit form {
  display: grid;
  gap: 10px;
}
.gold:not(:disabled),
.recruit button {
  background:#172127de;
  color:var(--text-primary);
  border: 2px solid #ffdf92;
  box-shadow: inset 0 0 0 1px #865933;
  font-weight: bold;
}
.gate-banner p {
  grid-column: 1/-1;
  text-align: center;
  background: #071b1bc9;
  color: #c7efd8;
  font-size: 12px;
  padding: 4px;
  margin: 0;
}
.camp,
details {
  padding: 15px;
}
header strong {
  margin-right: auto;
  font-size: 15px;
  color: #ffe6ac;
}
header img {
  width: 30px;
}
.party {
  margin: 8px 0;
}
.party article,
.vacant {
  background: #0b2523a6;
  border: 1px solid #456758;
  padding: 10px 3px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  text-align: center;
}
.vacant {
  border-style: dashed;
  justify-content: center;
  min-height: 96px;
}
article img {
  height: 56px;
  width: 56px;
  max-width: 100%;
}
article b {
  color: #cfb78a;
  font-size: 11px;
}
.prepared {
  color: #a4efb0;
}
.controls {
  justify-content: center;
}
.controls button {
  padding: 4px;
  font-size: 11px;
}
footer {
  margin-bottom: 8px;
}
.room {
  padding: 10px 0;
  border-top: 1px solid #b7caab38;
  margin-top: 8px;
}
.room div {
  flex: 1;
  min-width: 105px;
}
.notice,
.empty {
  text-align: center;
  color: #e9cb86;
  padding: 12px 0;
}
details {
  border: 1px solid #526448;
  background: #112622;
}
summary {
  cursor: pointer;
  color: #e3c482;
}
.recruit {
  color:var(--text-primary);
  margin-top: 16px;
}
.recruit label {
  display: grid;
  gap: 5px;
}
.recruit input,
.recruit select {
  width: 100%;
  min-width: 0;
  padding: 9px;
  background:#172127de;
  color:var(--text-primary);
  border: 1px solid #907447;
}
@media (max-width: 720px) {
  .gates {
    grid-template-columns: none;
    grid-auto-flow: column;
    grid-auto-columns: minmax(112px, 1fr);
    overflow-x: auto;
    padding: 2px 2px 6px;
    scroll-snap-type: x proximity;
  }
  .gates button {
    scroll-snap-align: start;
  }
  .party {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .gate-banner {
    grid-template-columns: 30% minmax(0, 1fr);
    gap: 6px;
    padding: 10px;
  }
  .guardian {
    height: 105px;
  }
  .offers {
    grid-column: 1/-1;
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .prizes img {
    width: 28px;
    height: 28px;
  }
  .prizes {
    gap: 3px;
  }
  h2 {
    font-size: 16px;
  }
  .gate-banner p {
    font-size: 10px;
  }
  .camp {
    padding: 10px;
  }
  .room small {
    display: block;
  }
  .room span {
    font-size: 10px;
  }
  .room button {
    padding: 6px;
  }
}
</style>
