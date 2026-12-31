<script setup lang="ts">
import { tabStorage } from '../services/authSession'
import { computed, ref, watch, onMounted, onBeforeUnmount } from 'vue'
import { gameRequestId, gameSocket } from '../services/gameSocket'
import { useGameDataStore, usePlayerStore } from '../stores/game'
import { useRaidStore } from '../stores/raid'
import { sceneVideoEnabled, usePreferences } from '../composables/usePreferences'
import { useSceneBackground } from '../composables/useSceneBackground'
import { roots } from '../utils/spiritRoots'
import { resolveRaidVfx } from './battle/battleChoreography'
import { actorPortraitPath, assetUrl, videoAsset } from '../utils/assets'
import { ensureVfxReady, isVfxReady, preloadVfx, resolvedVfxUrl } from '../utils/vfxPreload'
import type { Raid, Slot } from '../types/raid'
import PixelModal from './pixel/PixelModal.vue'

const props = defineProps<{ raid: Raid }>()
const raidBackground = useSceneBackground(() => assetUrl(props.raid.background))
const emit = defineEmits<{ close: [] }>()
const player = usePlayerStore(),
  data = useGameDataStore(),
  store = useRaidStore(),
  prefs = usePreferences()
const me = computed(() => props.raid.members.find((m) => m.playerId === player.player?.id)!)
const boss = computed(() => props.raid.boss)
const active = computed(() => props.raid.status === 'ACTIVE')
const victory = computed(() => props.raid.status === 'VICTORY')
const submitted = computed(() => props.raid.members.filter((m) => m.actionSubmitted).length)
const alive = computed(() => props.raid.members.filter((m) => !m.downed))
const journal = computed(() => {
  const { roundLogs, telegraph } = props.raid
  return telegraph ? roundLogs.filter((line) => !line.endsWith(telegraph)).slice(-2) : roundLogs.slice(-3)
})
const reward = computed(() => props.raid.settlement?.reward)
const item = (code: string) => data.bundle?.items.find((i) => i.code === code)
const introKey = 'wangchen-raid-intro'
const intro = ref(
  sceneVideoEnabled.value &&
    props.raid.round === 1 &&
    active.value &&
    tabStorage.getItem(introKey) !== props.raid.raidId,
)
const offset = ref(Date.now() - props.raid.serverTime),
  clock = ref(Date.now())
const time = computed(() =>
  Math.max(0, Math.ceil((props.raid.roundDeadlineAt - clock.value + offset.value) / 1000)),
)
const pending = ref(''),
  error = ref(''),
  label = ref(''),
  picking = ref<Slot>(),
  chosen = ref<number>()
const locked = computed(
  () =>
    !active.value ||
    me.value.actionSubmitted ||
    !!pending.value ||
    me.value.downed ||
    !time.value ||
    gameSocket.status.value !== 'connected',
)
const targets = computed(() => {
  const fallen = props.raid.members.filter((m) => m.downed && !m.revived)
  return picking.value?.config.useEffect?.type === 'RAID_REVIVE' && fallen.length
    ? fallen
    : [...alive.value].sort((a, b) => a.hp / a.maxHp - b.hp / b.maxHp)
})
const skills = computed(() =>
  Array.from({ length: 4 }, (_, i) => me.value.skills.find((s, index) => (s.config.slot ?? index + 1) === i + 1)),
)
const medicines = computed(() => [...me.value.items].sort((a, b) => priority(a) - priority(b)))
function priority(v: Slot) {
  switch (v.config.useEffect?.type) {
    case 'RAID_REVIVE': return 0
    case 'DUAL_RECOVERY': return 1
    case 'HEAL': return 2
    case 'RESTORE_MP': return 3
    default: return 4
  }
}
const page = ref(0)
const potions = computed(() => Array.from({ length: 3 }, (_, i) => medicines.value[page.value * 3 + i]))
function unavailable(v: Slot) {
  return (
    v.availableRound > props.raid.round ||
    (v.config.useEffect?.type === 'DUAL_RECOVERY' && me.value.hp >= me.value.maxHp && me.value.mp >= me.value.maxMp) ||
    (v.config.mpCost ?? 0) > me.value.mp ||
    (v.config.combatUseLimit != null && (!v.quantity || v.used >= v.config.combatUseLimit))
  )
}
function select(v?: Slot) {
  if (!v || unavailable(v) || locked.value) return
  if (v.config.code === 'skill_talisman_heal' || v.config.useEffect?.type === 'RAID_REVIVE') {
    picking.value = v
    chosen.value = targets.value[0]?.playerId
  } else send(v.config.mpCost == null ? 'ITEM' : 'SKILL', v)
}
function send(actionType: string, v?: Slot, targetPlayerId?: number) {
  if (locked.value) return
  error.value = ''
  const reqId = gameRequestId('raid')
  const payload = {
    raidId: props.raid.raidId,
    expectedRound: props.raid.round,
    actionType,
    targetPlayerId,
    skillCode: actionType === 'SKILL' ? v?.config.code : undefined,
    itemCode: actionType === 'ITEM' ? v?.config.code : undefined,
  }
  if (!gameSocket.send({ type: 'RAID_ACTION', reqId, payload })) {
    error.value = '传讯中断，正在重连。'
    return
  }
  label.value = v?.config.name ?? (actionType === 'ATTACK' ? '普攻' : '防御')
  picking.value = undefined
  pending.value = reqId
  clearTimeout(ack)
  ack = setTimeout(() => {
    if (pending.value === reqId) {
      pending.value = ''
      void store.restore()
    }
  }, 5000)
}
const panel = ref<HTMLElement>()
function key(e: KeyboardEvent) {
  const dialogs = document.querySelectorAll('.modal-wrap')
  if (!dialogs[dialogs.length - 1]?.contains(panel.value ?? null)) return
  if (
    e.repeat ||
    e.ctrlKey ||
    e.metaKey ||
    e.altKey ||
    intro.value ||
    locked.value ||
    picking.value ||
    e.target instanceof HTMLInputElement ||
    e.target instanceof HTMLTextAreaElement
  )
    return
  const k = e.key.toUpperCase()
  if (k === 'A' || k === 'D') send(k === 'A' ? 'ATTACK' : 'DEFEND')
  if ('1234'.includes(k)) select(skills.value[Number(k) - 1])
  if ('QWE'.includes(k)) select(potions.value['QWE'.indexOf(k)])
}
interface RaidFrame {
  id: string
  frame: string
  ally: boolean
  delay: string
  url: string
  loaded: boolean
}
const frames = ref<RaidFrame[]>([])
const warningVfx = 'vfx_boss_warning_sigil'
const warningUrl = ref('')
const batchKey = computed(() => JSON.stringify([props.raid.round, props.raid.status, props.raid.effects]))
let batchId = 0

function prepareEffects() {
  const batch = ++batchId
  const next = props.raid.effects.flatMap((code, n) =>
    resolveRaidVfx(code).map((fx, i) => ({
      ...fx,
      id: [batch, n, i].join('-'),
      delay: i * 125 + n * 190 + 'ms',
      url: isVfxReady(fx.frame) ? resolvedVfxUrl(fx.frame) : '',
      loaded: false,
    })),
  )
  void preloadVfx(next.map(fx => fx.frame))
  if (!next.length) {
    // Let visible frames finish, but never start a late image from an expired round.
    frames.value = frames.value.filter(fx => fx.loaded && !intro.value)
    return
  }
  frames.value = next
  for (const fx of frames.value) {
    if (fx.url) continue
    void ensureVfxReady(fx.frame).then(url => {
      if (batch === batchId) fx.url = url
    })
  }
}

async function onFrameLoad(event: Event, fx: RaidFrame) {
  const image = event.currentTarget as HTMLImageElement
  const source = image.currentSrc
  // Even a warm probe can be evicted. Check the actual element before starting its clock.
  try { await image.decode?.() } catch { /* Older browsers can still display a loaded PNG. */ }
  if (image.isConnected && image.currentSrc === source && image.complete && image.naturalWidth) fx.loaded = true
}
function removeFrame(fx: RaidFrame) {
  frames.value = frames.value.filter(entry => entry !== fx)
}
function onFrameError(event: Event, fx: RaidFrame) {
  // The global capture handler consumes CDN failures before this handler runs.
  const image = event.currentTarget as HTMLImageElement
  if (image.dataset.vfxFallback || fx.frame === 'vfx_hit_spark') return removeFrame(fx)
  image.dataset.vfxFallback = 'true'
  fx.loaded = false
  fx.frame = 'vfx_hit_spark'
  fx.url = resolvedVfxUrl(fx.frame)
}
watch(batchKey, prepareEffects)
watch([sceneVideoEnabled, active], ([enabled, playing]) => {
  if (!enabled || !playing) intro.value = false
})
watch(
  () => props.raid.revision,
  () => {
    offset.value = Date.now() - props.raid.serverTime
    if (me.value.actionSubmitted || !active.value) pending.value = ''
  },
)
watch(
  () => props.raid.round,
  () => {
    pending.value = ''
    picking.value = undefined
    label.value = ''
    error.value = ''
  },
)
let tick: ReturnType<typeof setInterval>, skip: ReturnType<typeof setTimeout>, ack: ReturnType<typeof setTimeout>
let unsubscribe: (() => void) | undefined
onMounted(() => {
  void ensureVfxReady(warningVfx).then(url => { warningUrl.value = url })
  prepareEffects()
  tabStorage.setItem(introKey, props.raid.raidId)
  skip = setTimeout(() => {
    intro.value = false
  }, 4600)
  tick = setInterval(() => {
    clock.value = Date.now()
  }, 200)
  document.addEventListener('keydown', key)
  unsubscribe = gameSocket.subscribe((frame) => {
    if (frame.type === 'ERROR' && pending.value && frame.reqId === pending.value) {
      pending.value = ''
      error.value = (frame.payload as { message?: string })?.message ?? '下令失败'
      void store.restore()
    }
  })
})
onBeforeUnmount(() => {
  batchId++
  clearInterval(tick)
  clearTimeout(skip)
  clearTimeout(ack)
  unsubscribe?.()
  document.removeEventListener('keydown', key)
})
</script>
<template>
  <PixelModal :title="raid.regionName + ' · 秘境共讨'" dismissible @close="emit('close')">
    <div ref="panel" class="raid" :class="{ reduced: prefs.reduceMotion }">
      <div v-if="intro && sceneVideoEnabled && active" class="intro">
        <video
          autoplay
          muted
          playsinline
          :src="videoAsset('fx-boss-encounter', 'mp4')"
          @ended="intro = false"
          @error="intro = false"
        ></video>
        <button @click="intro = false">跳过破封 ▸</button>
      </div>
      <template v-if="active">
        <header>
          <strong>第 {{ raid.round }} 回合</strong><span>指令 {{ submitted }} / {{ alive.length }}</span
          ><b>{{ time }} 秒</b>
        </header>
        <div class="meter"><i :style="{ width: Math.min(100, time * 4) + '%' }"></i></div>
        <p v-if="raid.telegraph" role="alert" class="warning">⚠ {{ raid.telegraph }}</p>
      </template>
      <div
        class="field"
        :class="{ finished: !active }"
        :style="{ backgroundImage: 'linear-gradient(#10182555,#06171999),url(' + JSON.stringify(raidBackground) + ')' }"
      >
        <div class="boss">
          <strong
            ><img width="25" :src="assetUrl('icons/首领骷髅.png')" alt="" /> {{ boss.config.name }} ·
            {{ ['初阵', '变阵', '绝阵'][boss.phase] }}</strong
          >
          <div class="meter health"><i :style="{ width: (boss.hp / boss.maxHp) * 100 + '%' }"></i></div>
          <small
            >{{ boss.hp }} / {{ boss.maxHp }}
            <b v-if="boss.attackBonus">攻 +{{ Math.round(boss.attackBonus * 100) }}%</b>
            <b v-if="boss.weakUntil >= raid.round">霜禁 ↓</b></small
          >
          <img class="beast" :src="assetUrl(boss.config.portrait)" alt="" />
          <img v-if="raid.telegraph && warningUrl" class="sigil" :src="warningUrl" alt="蓄力" />
        </div>
        <div v-if="active" class="allies">
          <article
            v-for="m in raid.members"
            :key="m.playerId"
            :class="{ down: m.downed, own: me.playerId === m.playerId }"
          >
            <img class="hero" :src="actorPortraitPath(m.avatarCode)" alt="" />
            <strong>{{ m.daoName }} · {{ roots[m.spiritRoot] }}</strong>
            <div class="meter"><i :style="{ width: (m.hp / m.maxHp) * 100 + '%' }"></i></div>
            <div class="meter mp"><i :style="{ width: (m.mp / Math.max(1, m.maxMp)) * 100 + '%' }"></i></div>
            <div v-if="m.shield" class="meter shield">
              <i :style="{ width: Math.min(100, (m.shield / m.maxHp) * 100) + '%' }"></i>
            </div>
            <small class="vitals"
              ><span>{{ m.hp }} 血</span> <span>{{ m.mp }} 灵</span></small
            >
            <small v-if="m.buffs.length">{{ m.buffs.map((b) => b.name).join(' · ') }}</small>
            <b>{{ m.downed ? '重伤倒地' : m.actionSubmitted ? '✓ 已令' : '思索中' }}</b>
          </article>
        </div>
        <div class="effects" aria-hidden="true">
          <template v-for="fx in frames" :key="fx.id">
            <img
              v-if="fx.url"
              :class="{ ally: fx.ally, play: fx.loaded && !intro }"
              :style="{ '--fx-delay': fx.delay }"
              :src="fx.url"
              alt=""
              @load="onFrameLoad($event, fx)"
              @error="onFrameError($event, fx)"
              @animationend="removeFrame(fx)"
            />
          </template>
        </div>
      </div>
      <template v-if="active">
        <div class="journal" aria-live="polite">
          <p v-for="(line, i) in journal" :key="i">{{ line }}</p>
        </div>
        <div v-if="picking" class="targets">
          <button
            v-for="m in targets"
            :key="m.playerId"
            :aria-pressed="chosen === m.playerId"
            @click="chosen = m.playerId"
          >
            {{ m.daoName }} · {{ m.hp }} 血
          </button>
          <button class="key" @click="send(picking.config.mpCost == null ? 'ITEM' : 'SKILL', picking, chosen)">
            确认救治</button
          ><button @click="picking = undefined">取消</button>
        </div>
        <div v-else class="orders">
          <div v-for="(row, k) in [skills, potions]" :key="k" class="slots">
            <button
              v-for="(slot, i) in row"
              :key="i"
              :disabled="locked || !slot || unavailable(slot)"
              :title="slot?.config.description"
              @click="select(slot)"
            >
              <small>{{ k ? 'QWE'[i] : i + 1 }}</small>
              <template v-if="slot"
                ><img width="28" :src="assetUrl('icons/' + slot.config.icon)" alt="" />{{ slot.config.name }}
                <small>{{
                  slot.availableRound > raid.round
                    ? '冷却 ' + (slot.availableRound - raid.round)
                    : k
                      ? '×' + slot.quantity
                      : slot.config.mpCost + '灵'
                }}</small> </template
              ><span v-else>空槽</span>
            </button>
            <button
              v-if="k"
              :disabled="medicines.length <= 3"
              @click="page = (page + 1) % Math.ceil(medicines.length / 3)"
            >
              换药 ↻
            </button>
          </div>
          <div class="basic">
            <button :disabled="locked" @click="send('ATTACK')">A 普攻</button
            ><button :disabled="locked" @click="send('DEFEND')">D 防御 · 减伤40% 回灵10%</button>
          </div>
        </div>
        <p class="hint" role="status">
          {{
            error ||
            (me.downed
              ? '重伤倒地，等待队友救援。'
              : me.actionSubmitted || pending
                ? '已下达' + (label ? '【' + label + '】' : '指令') + '，等待其余道友…'
                : gameSocket.status.value !== 'connected'
                  ? '正在重连，超时自动普攻。'
                  : '全员下令即结算 · 超时自动普攻')
          }}
        </p>
      </template>
      <section v-else class="outcome" :class="{ defeat: !victory }">
        <h3>{{ victory ? '破阵成功 · 诛灭【' + boss.config.name + '】' : '秘境护阵触发 · 重伤退场' }}</h3>
        <p v-if="!victory">全员保留 10% 气血，道基无损（未删号）。本次钥匙与精力不退还。</p>
        <table>
          <thead>
            <tr>
              <th>道友</th>
              <th>伤害</th>
              <th>治疗</th>
              <th>承盾</th>
              <th>贡献</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="m in raid.settlement?.ranking" :key="m.playerId">
              <td>{{ m.daoName }}<b v-if="m.mvp">破阵魁首</b></td>
              <td>{{ m.damage }}</td>
              <td>{{ m.healing }}</td>
              <td>{{ m.absorbed }}</td>
              <td>{{ +m.contribution.toFixed(1) }}</td>
            </tr>
          </tbody>
        </table>
        <div v-if="reward" class="loot">
          <strong>本人所得 · 修为 +{{ reward.exp }} · 灵石 +{{ reward.spiritStones }}</strong
          ><small v-if="raid.settlement?.ranking.find((m) => m.playerId === me.playerId)?.mvp"
            >破阵魁首额外 20% 已计入</small
          >
          <span v-for="d in reward.drops" :key="d.itemCode"
            ><img width="28" :src="assetUrl('icons/' + item(d.itemCode)?.icon)" alt="" />
            {{ item(d.itemCode)?.name }} ×{{ d.quantity }}</span
          >
        </div>
        <button @click="emit('close')">返回队伍重整</button>
      </section>
    </div>
  </PixelModal>
</template>
<style scoped>
:global(.modal-wrap:has(.raid)) {
  width: min(940px, 96vw);
  max-width: 940px;
}
.raid {
  position: relative;
  margin-top: 10px;
  background: #0d2222;
  color: #eadab0;
  border: 3px ridge #af9055;
  font-size: 13px;
  line-height: 1.5;
  overflow-wrap: anywhere;
  text-align: center;
}
.raid p {
  margin: 0;
  font-size: inherit;
  line-height: 1.55;
}
.raid small {
  display: inline;
  margin: 0;
  line-height: 1.4;
  color: #d7e0ca;
}
.boss strong,
.loot span {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
}
.boss small {
  color: #ffdf98;
}
.loot strong,
.loot small {
  flex-basis: 100%;
}
.loot small {
  color: #865d29;
}
.slots button {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  flex-wrap: wrap;
}
.raid .slots button img {
  display: inline-block;
}
img {
  image-rendering: pixelated;
  vertical-align: middle;
  object-fit: contain;
}
.intro {
  position: absolute;
  inset: 0;
  z-index: 4;
  background: #051313;
}
video {
  width: 100%;
  height: 100%;
  object-fit: contain;
}
.intro button {
  position: absolute;
  right: 10px;
  bottom: 10px;
}
header,
.basic,
.targets,
.loot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  justify-content: center;
  padding: 7px;
}
header {
  justify-content: space-between;
  padding-inline: 16px;
}
header b {
  color: #ffc776;
}
.meter {
  height: 6px;
  background: #101516;
  position: relative;
}
.meter i {
  display: block;
  height: 100%;
  background: #cd5140;
}
.raid > .meter i {
  background: #edc77d;
}
.mp i {
  background: #4f9fc2;
}
.shield i {
  background: #ffc45e;
}
.warning {
  background: #6f2822;
  color: #ffdb9d;
  padding: 5px;
  animation: ember 1s alternate infinite;
}
.field {
  display: grid;
  grid-template-columns: minmax(0, 1.3fr) minmax(0, 1fr);
  align-items: center;
  gap: 10px;
  position: relative;
  background-size: cover;
  background-position: center;
  padding: 16px;
  isolation: isolate;
  overflow: hidden;
  text-shadow: 0 2px 2px black;
}
.boss {
  position: relative;
  grid-column: 2;
  grid-row: 1;
  text-align: center;
  color: #ffde93;
  font-size: 16px;
}
.boss strong,
.boss small {
  background: #151013bb;
  padding: 3px 8px;
}
.health {
  height: 12px;
  border: 1px solid #cb9e62;
  margin: 5px 0;
}
.health::before,
.health::after {
  content: '';
  position: absolute;
  inset: 0 auto 0 35%;
  width: 2px;
  background: #eac385;
}
.health::after {
  left: 70%;
}
.beast,
.sigil {
  width: 100%;
  height: clamp(155px, 23vh, 210px);
  display: block;
  filter: drop-shadow(0 8px 7px #0008);
}
.sigil {
  position: absolute;
  bottom: 0;
  mix-blend-mode: screen;
  animation: ember 0.85s alternate infinite;
}
.allies {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 5px;
}
article {
  min-width: 0;
  flex: 1;
  display: grid;
  gap: 4px;
  font-size: 11px;
  color: #ebebcd;
  padding: 5px;
  background: linear-gradient(transparent 32%, #0b1d20e6 55%);
  border-bottom: 2px solid #7a9983;
}
.hero {
  width: 100%;
  height: clamp(62px, 11vw, 126px);
  object-position: center bottom;
  filter: drop-shadow(0 3px 5px #000a);
}
.own {
  border-color: #ebc460;
  color: #ffda89;
}
.down {
  filter: grayscale(1);
}
article b {
  color: #a7e4b1;
}
article small {
  font-size: 10px;
}
.raid .vitals {
  display: flex;
  justify-content: center;
  flex-wrap: wrap;
  gap: 0 6px;
}
.vitals span {
  white-space: nowrap;
}
.effects {
  pointer-events: none;
  position: absolute;
  inset: 0;
  mix-blend-mode: screen;
}
.effects img {
  position: absolute;
  width: 44%;
  height: 95%;
  right: 0;
  opacity: 0;
  animation: none;
}
.effects img.play {
  animation: flash 0.65s ease-out var(--fx-delay) both;
}
.effects .ally {
  left: 0;
  width: 55%;
}
.journal {
  background: #091c1c;
  font-size: 11px;
  color: #b5c9b9;
  padding: 5px;
  min-height: 60px;
}
.journal p:last-child {
  color: #f9daa0;
}
.orders {
  padding: 8px 12px 0;
}
.slots {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 6px;
  margin-bottom: 5px;
}
button {
  padding: 6px;
  border: 1px solid #7d966b;
  background: #204439;
  color: #ffe6b4;
  font-size: 12px;
  white-space: normal;
  line-height: 1.45;
  min-width: 0;
}
button:disabled {
  opacity: 0.55;
}
.key,
.basic button,
button[aria-pressed='true'] {
  background: #72502a;
  border-color: #cbaa66;
}
button:not(:disabled):hover {
  border-color: #ffdc8a;
}
.slots button {
  padding: 5px 2px;
}
.slots small {
  font-size: 10px;
  color: #dfc183;
  padding: 0 3px;
}
.basic {
  padding: 2px 0;
}
.basic button {
  flex: 1;
}
.hint {
  padding: 7px;
  color: #e6c17b;
  font-size: 12px;
}
.outcome {
  padding: 12px;
  background: #f2dfb5;
  color: #49361e;
}
.defeat {
  border: 3px double #517569;
}
h3 {
  margin: 4px 0 10px;
}
table {
  table-layout: fixed;
  width: 100%;
  font-size: 12px;
  margin: 12px 0;
}
td,
th {
  padding: 5px 0;
  border-bottom: 1px solid #b89c72;
}
td b {
  color: #995915;
  display: block;
}
.loot {
  margin-bottom: 10px;
}
.finished {
  display: block;
}
.finished .beast {
  height: 92px;
}
@keyframes ember {
  to {
    filter: brightness(1.35);
  }
}
@keyframes flash {
  0%,
  100% {
    opacity: 0;
  }
  35% {
    opacity: 1;
  }
}
.reduced * {
  animation: none !important;
}
@keyframes vfx-static {
  0% { opacity: 0; }
  12%, 80% { opacity: 0.95; }
  100% { opacity: 0; }
}
.raid.reduced .effects img.play {
  animation: vfx-static 0.55s linear var(--fx-delay) both !important;
}
@media (prefers-reduced-motion: reduce) {
  .raid * {
    animation: none !important;
  }
  .effects img.play {
    animation: vfx-static 0.55s linear var(--fx-delay) both !important;
  }
}
@media (max-width: 680px) {
  .field {
    grid-template-columns: minmax(0, 1fr);
    padding: 6px;
    gap: 2px;
  }
  .boss {
    grid-area: 1/1;
    font-size: 12px;
  }
  .beast,
  .sigil {
    height: 100px;
  }
  .hero {
    height: 66px;
  }
  .allies {
    gap: 3px;
  }
  article {
    font-size: 10px;
    padding: 3px;
    gap: 2px;
  }
  article small {
    font-size: 9px;
  }
  .effects img {
    top: 0;
    width: 100%;
    height: 50%;
  }
  .effects .ally {
    top: 50%;
    width: 100%;
  }
  .orders {
    padding: 6px 4px 0;
  }
  .slots {
    gap: 3px;
  }
  .slots button {
    font-size: 10px;
    display: flex;
    gap: 2px;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    padding: 3px 0;
  }
  .slots small:first-child {
    display: none;
  }
  .slots img {
    width: 22px;
  }
  .basic button {
    padding: 5px 0;
    font-size: 10px;
  }
  .basic button:last-child {
    flex: 2;
  }
  .raid {
    font-size: 11px;
  }
  .raid .warning {
    font-size: 12px;
  }
  .journal {
    font-size: 11px;
    min-height: 0;
  }
  .hint {
    font-size: 10px;
  }
  table {
    font-size: 10px;
  }
  .outcome {
    padding: 6px;
  }
}
</style>
