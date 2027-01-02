<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { actorCenterY, assetUrl } from '../../utils/assets'
import { useBattle } from '../../composables/useBattle'
import { usePreferences } from '../../composables/usePreferences'
import { useSceneBackground } from '../../composables/useSceneBackground'
import type { BattleItem, BattleSide, BattleSkill, BattleSnapshot, BattleUnit } from '../../types/battle'
import PixelPanel from '../pixel/PixelPanel.vue'
import PixelButton from '../pixel/PixelButton.vue'
import BattleUnitCard from './BattleUnitCard.vue'
import { battleAsset, number, record, text } from './battleSnapshot'
import { isDeathSnapshot } from '../../services/playerDeath'
import { useAuthStore } from '../../stores/game'
import BattleVfxLayer from './BattleVfxLayer.vue'
import { applyImpact, choreography, impactCues, phaseDurations, hitStopMs, preloadBattleVfx, turnEvents, type BattleCue, type Playback } from './battleChoreography'
import { initializePixelAudio, stopPixelAudio, playCastChime, playSlash, playThunder, playShieldBlock, playHeal, playFlee, playHitLight, playHitHeavy } from '../../services/pixelAudio'

const props = defineProps<{ battleId: string; initialSnapshot?: unknown }>()
const emit = defineEmits<{ close: [snapshot?: BattleSnapshot]; finished: [snapshot?: BattleSnapshot]; reincarnate: [] }>()
const auth = useAuthStore()
const { snapshot, connection, error, isAwaitingTurn, isRecovering, sessionMissing, isFinished, canAct,
  attack, flee, castSkill, useItem, skillDisabledReason, itemDisabledReason, reconnect,
} = useBattle({ battleId: () => props.battleId, initialSnapshot: () => props.initialSnapshot,
  onFinished: state => emit('finished', state) })
const arenaBackground = useSceneBackground(() => snapshot.value
  ? battleAsset(snapshot.value.background, 'scenes', '问道剑巅.webp') : '')

const panel = ref<HTMLElement | null>(null)
const resultSurface = ref<HTMLElement | null>(null)
const journal = ref<HTMLElement | null>(null)
const isPresenting = ref(false)
const isConsoleBusy = computed(() => isAwaitingTurn.value || isPresenting.value || isRecovering.value)
const hoveredSlot = ref('')
const dismissedHoverSlot = ref('')
const reducedMotion = ref(false)
const preferences = usePreferences()
const activeLog = ref('')
const actionsReady = computed(() => canAct.value && !isPresenting.value)
const isDeath = computed(() => isDeathSnapshot(snapshot.value))
const showResult = computed(() => isFinished.value && !isPresenting.value)
const slots = computed(() => [1, 2, 3, 4].map(slot => ({ slot, skill: snapshot.value?.skills.find(skill => skill.slot === slot) })))
const potionKeys = ['Q', 'W', 'E'] as const
const potionNames = ['回春丹位', '回灵丹位', '增益丹位'] as const
function potionKind(item: BattleItem) {
  const effect = text(record(item.useEffect).type)
  if (effect === 'DUAL_RECOVERY' || effect === 'HEAL' || effect === 'HEAL_AND_SHIELD' || /elixir_hp|heal|回春/.test(item.itemCode + item.name)) return 0
  if (effect === 'RESTORE_MP' || /elixir_mp|restore_mp|回灵/.test(item.itemCode + item.name)) return 1
  return 2
}
// One entry per code, but keep the ID of a usable stack for the server command.
const pillStacks = computed(() => {
  const byCode = new Map<string, { item: BattleItem; stock: number }>()
  for (const item of snapshot.value?.items ?? []) {
    if (item.usableInBattle === false) continue
    const stack = byCode.get(item.itemCode)
    if (!stack) byCode.set(item.itemCode, { item, stock: item.quantity })
    else {
      stack.stock += item.quantity
      if (stack.item.quantity <= 0 && item.quantity > 0) stack.item = item
    }
  }
  return byCode
})
function itemStock(item: BattleItem) {
  return pillStacks.value.get(item.itemCode)?.stock ?? 0
}
// A missing category never moves another potion onto its shortcut.
const potionChoices = computed(() => {
  const choices = potionKeys.map(() => [] as BattleItem[])
  for (const { item } of pillStacks.value.values()) choices[potionKind(item)].push(item)
  return choices
})
const preferredPills = ref<string[]>([])
const pillboxOpen = ref(false), pillboxToggle = ref<HTMLButtonElement>()
const pillFilter = ref(0), pinning = ref(''), pillHint = ref('')
const stocked = computed(() => potionChoices.value.flat().filter(item => itemStock(item) > 0))
const boxItems = computed(() => stocked.value.filter(item => !pillFilter.value
  || (potionKind(item) === 2 ? 2 : 1) === pillFilter.value))
const pills = computed(() => potionChoices.value.map((items, index) =>
  pillStacks.value.get(preferredPills.value[index])?.item
  ?? items.find(item => item.quantity > 0) ?? items[0]))
function switchPotion(index: number, choice: string | Event) {
  preferredPills.value[index] = typeof choice === 'string' ? choice : (choice.target as HTMLSelectElement).value
  pinning.value = ''
  pillHint.value = '已设为快捷丹位 ' + potionKeys[index]
  pillboxToggle.value?.focus({ preventScroll: true })
}
function toggleBox() {
  pillboxOpen.value = !pillboxOpen.value
  if (pillboxOpen.value) {
    pillFilter.value = 0
    void nextTick(() => {
      const drawer = panel.value?.querySelector<HTMLElement>('.box-drawer')
      if (!drawer) return
      // On short screens keep the drawer in view first, then as much of the controls as fits.
      panel.value?.querySelector('.battle-basic-actions')?.scrollIntoView({ block: 'nearest' })
      drawer.scrollIntoView({ block: 'nearest' })
      drawer.querySelector('button')?.focus({ preventScroll: true })
    })
  }
  pinning.value = pillHint.value = ''
  if (!pillboxOpen.value) void nextTick(() => pillboxToggle.value?.focus())
}
function outsideBox(event: Event) {
  if (pillboxOpen.value && event.target instanceof Element && !event.target.closest('.pillbox, .box-drawer')) pillboxOpen.value = false
}
function takeFromBox(item: BattleItem) {
  pillHint.value = itemReason(item)
  if (!actionsReady.value && !pillHint.value) pillHint.value = '正在结算回合，请稍候'
  if (pillHint.value) return
  toggleBox()
  performItem(item)
}
watch(showResult, done => { if (done) pillboxOpen.value = false })
const orderedUnits = computed(() => snapshot.value ? [snapshot.value.player, snapshot.value.enemy].sort((a, b) => b.spd - a.spd) : [])
const connectionLabel = computed(() => ({ idle: '待连接', connecting: '正在传音', connected: '战局已连接', reconnecting: '断线重连中', offline: '网络已断开', unauthenticated: '会话已失效', closed: '战局已结束', dead: '道消身陨' })[connection.value])
const actionBlockReason = computed(() => {
  if (isFinished.value) return '战斗已结束'
  if (sessionMissing.value) return '当前已无战局'
  if (isRecovering.value) return '正在恢复战况'
  if (connection.value !== 'connected') return '等待战局连接'
  if (isAwaitingTurn.value) return '等待战况回传'
  if (isPresenting.value) return '本回合反馈中'
  if (!canAct.value) return '等待战况同步'
  return ''
})
const commandHint = computed(() => isPresenting.value ? '正在呈现本回合战况 · 请稍候'
  : actionBlockReason.value || '轮到你了 · 1–4 神通 · Q W E 丹药 · A 普攻 · R 逃跑')
const tribulationDeath = computed(() => snapshot.value?.deathSummary?.cause === 'TRIBULATION')
const substituteSaved = computed(() => snapshot.value?.status === 'DEFEAT' && snapshot.value.substituteSaved === true)
const resultTitle = computed(() => substituteSaved.value ? '替劫脱险 · 灵偶已碎' : tribulationDeath.value ? '渡劫陨落' : isDeath.value ? '道消身陨' : ({ ACTIVE: '激战正酣', VICTORY: '剑定乾坤', DEFEAT: '斗法落败 · 账号保留', FLED: '留得青山在', EXPIRED: '战局已散' })[snapshot.value?.status ?? 'ACTIVE'])
const resultDescription = computed(() => substituteSaved.value
  ? '你气血耗尽之际，储物袋中的「替劫灵偶」已自动消耗替死，免于身死道消。当前气血留存 ' + (snapshot.value?.savedHp ?? snapshot.value?.player.hp) + ' / ' + snapshot.value?.player.maxHp + '，请速回洞府疗伤。'
  : isDeath.value ? '此世仙途已终。账号、角色与物品已永久删除，旧账号无法再次登录；可轮回注册新号。' : ({ ACTIVE: '', VICTORY: '妖兽已伏，机缘入囊。', DEFEAT: '本次结算未销号，可返回洞府调息。', FLED: '已脱离战斗，且待来日。', EXPIRED: '此番战局已结束，请返回历练。' })[snapshot.value?.status ?? 'ACTIVE'])
const deathTime = computed(() => { const value = snapshot.value?.deathSummary?.diedAt; return value && Number.isFinite(Date.parse(value)) ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '未收到准确时辰' })
function signed(value: unknown) { const amount = number(value); return (amount >= 0 ? '+' : '') + amount.toLocaleString('zh-CN') }
const proficiency = computed(() => {
  const rewards = snapshot.value?.rewards
  const entries = rewards?.skillProficiency ?? rewards?.proficiencyChanges
  if (Array.isArray(entries)) return entries.map(value => {
    const row = record(value)
    const rank = row.leveledUp && row.newLevel ? ' · 精进至第 ' + number(row.newLevel) + ' 重' : ''
    return text(row.name, text(row.skillCode, '神通')) + ' ' + signed(row.gained ?? row.amount ?? row.proficiency) + rank
  })
  return Object.entries(record(entries)).map(([code, amount]) => code + ' ' + signed(amount))
})

type Side = BattleSide
type Feedback = BattleCue & { key: number; line: number }
const sides: Side[] = ['player', 'enemy']
const feedback = ref<Feedback[]>([])
const playback = ref<Playback | null>(null)
const struck = ref<Side | ''>('')
const hitFlash = ref(false)
const dying = ref<Side | ''>('')
const displayedUnits = ref<Record<Side, BattleUnit> | null>(null)
const units = computed(() => displayedUnits.value ?? snapshot.value)
const arenaShake = ref('')
const ruleText = computed(() => '每个 IP 仅限 1 个存活账号。普通修士战败身亡即永久销号；不敌请及时服药或尝试逃跑，逃跑可能失败。' + (auth.role === 'GM' ? 'GM 默认受战败保号保护；若服务端开启 GM 永久死亡，同样会销号，以实际结算为准。' : '销号后可重新注册。'))
let feedbackSequence = 0
let playbackSequence = 0
let playbackEndsAt = 0
let activePanel = false
let closing = false
let cleanupAudio: (() => void) | undefined
let previousFocus: HTMLElement | null = null
let motionQuery: MediaQueryList | undefined
const timers = new Set<ReturnType<typeof setTimeout>>()
function later(callback: () => void, delay: number) {
  const timer = setTimeout(() => { timers.delete(timer); callback() }, delay)
  timers.add(timer)
}
function clearAnimations() {
  timers.forEach(clearTimeout); timers.clear(); playbackEndsAt = 0; stopPixelAudio()
  feedback.value = []; playback.value = null; struck.value = dying.value = ''; arenaShake.value = ''; hitFlash.value = false
  activeLog.value = ''; isPresenting.value = false
  displayedUnits.value = snapshot.value ? { player: { ...snapshot.value.player }, enemy: { ...snapshot.value.enemy } } : null
}
function float(cue: BattleCue) {
  const occupied = new Set(feedback.value.filter(entry => entry.side === cue.side).map(entry => entry.line))
  let line = 0
  while (occupied.has(line)) line++
  const entry = { ...cue, key: ++feedbackSequence, line }
  feedback.value.push(entry)
  later(() => { feedback.value = feedback.value.filter(value => value.key !== entry.key) }, reducedMotion.value ? 650 : 950)
}
const dodging = computed(() => {
  const frame = playback.value
  return frame?.phase === 'IMPACT' && frame.event.dodged && !frame.reduced ? frame.event.target : null
})
function impact(p: Playback, state: BattleSnapshot) {
  displayedUnits.value = applyImpact(displayedUnits.value ?? { player: { ...state.player }, enemy: { ...state.enemy } }, p.event, state)
  impactCues(p.event).forEach(float)
  if (p.event.dodged) return
  if (p.event.damage || p.event.shieldAbsorbed) {
    if (!p.reduced) {
      struck.value = p.event.target; hitFlash.value = true
      arenaShake.value = p.move.shake === 'none' ? '' : 'shake-' + p.move.shake
      later(() => { hitFlash.value = false }, 80)
      later(() => { struck.value = ''; arenaShake.value = '' }, p.move.shake === 'heavy' ? 240 : p.move.shake === 'medium' ? 180 : 120)
    }
    if (p.event.crit || p.event.killed || p.event.kind === 'CAST_SKILL') playHitHeavy(); else playHitLight()
  }
  if (p.event.shieldAbsorbed) playShieldBlock()
  if (p.event.healHp || p.event.restoreMp) playHeal()
  if (p.event.buffCode && /shield|glow/.test(p.event.buffCode)) playShieldBlock()
}
function present(state: BattleSnapshot, previous: BattleSnapshot) {
  const events = turnEvents(state, previous)
  if (!events.length) { if (!isPresenting.value) displayedUnits.value = { player: { ...state.player }, enemy: { ...state.enemy } }; return }
  if (!isPresenting.value) displayedUnits.value = { player: { ...previous.player }, enemy: { ...previous.enemy } }
  isPresenting.value = true
  let cursor = Math.max(0, playbackEndsAt - Date.now())
  for (const event of events) {
    const p: Playback = { event, move: choreography(event), phase: 'CAST', key: ++playbackSequence, reduced: reducedMotion.value, hitStop: false }
    const begin = cursor
    const setPhase = (phase: Playback['phase']) => {
      playback.value = { ...p, phase, hitStop: phase === 'IMPACT' && !event.dodged && !p.reduced && (event.damage > 0 || event.shieldAbsorbed > 0) }
      if (phase === 'CAST') {
        const log = state.recentLogs.find(log => log.text.includes('【' + event.actionName + '】'))
        activeLog.value = log ? log.round + ':' + log.text : ''; playCastChime()
      }
      if (phase === 'RELEASE') {
        if (p.move.move === 'thunder') playThunder()
        else if (p.move.move === 'flee') playFlee()
        else if (p.move.move === 'melee' || p.move.move === 'projectile') playSlash()
      }
      if (phase === 'IMPACT') {
        impact(p, state)
        later(() => { if (playback.value?.key === p.key) playback.value = { ...playback.value, hitStop: false } }, hitStopMs)
      }
      if (phase === 'FINISH' && event.killed) dying.value = event.target
    }
    if (p.reduced) {
      later(() => setPhase('IMPACT'), begin)
      cursor += 180
    } else {
      later(() => setPhase('CAST'), begin)
      later(() => setPhase('RELEASE'), begin + phaseDurations.CAST)
      later(() => setPhase('IMPACT'), begin + phaseDurations.CAST + phaseDurations.RELEASE)
      later(() => setPhase('FINISH'), begin + phaseDurations.CAST + phaseDurations.RELEASE + phaseDurations.IMPACT + hitStopMs)
      cursor += Object.values(phaseDurations).reduce((sum, duration) => sum + duration, 0) + hitStopMs
    }
    if (event.killed) cursor += p.reduced ? 180 : 350
  }
  const completeAt = Date.now() + cursor
  playbackEndsAt = completeAt
  later(() => {
    if (playbackEndsAt !== completeAt) return
    displayedUnits.value = { player: { ...state.player }, enemy: { ...state.enemy } }
    playback.value = null; activeLog.value = ''; isPresenting.value = false
  }, cursor)
}
watch(snapshot, (state, previous) => {
  if (!state) return
  if (!previous || state.battleId !== previous.battleId) { clearAnimations(); preloadBattleVfx(state); return }
  // Recovery snapshots reconcile the HUD without replaying an already resolved turn.
  if (isRecovering.value) { clearAnimations(); return }
  if (state.revision <= previous.revision) return
  present(state, previous)
}, { flush: 'sync', immediate: true })
watch(() => snapshot.value?.recentLogs, async () => {
  await nextTick(); if (journal.value) journal.value.scrollTop = journal.value.scrollHeight
}, { immediate: true })
watch(() => props.battleId, clearAnimations, { flush: 'sync' })
watch(isRecovering, value => { if (value) clearAnimations() }, { flush: 'sync' })
watch(connection, value => { if (value !== 'connected' && !isFinished.value) clearAnimations() })
watch(isConsoleBusy, value => { if (value) dismissedHoverSlot.value = hoveredSlot.value }, { flush: 'sync' })
watch(showResult, async value => {
  if (!value) return
  await nextTick(); if (activePanel && !closing) resultSurface.value?.focus({ preventScroll: true })
}, { flush: 'post' })

function skillReason(skill?: BattleSkill) {
  const intrinsic = skillDisabledReason(skill)
  if (intrinsic) return intrinsic
  const player = snapshot.value?.player
  if (skill && text(record(skill.effect).type) === 'HEAL' && player && player.hp >= player.maxHp) return '气血已满'
  return actionBlockReason.value
}
function itemReason(item?: BattleItem) {
  const intrinsic = itemDisabledReason(item)
  if (intrinsic) return intrinsic
  const player = snapshot.value?.player, effect = text(record(item?.useEffect).type)
  if (player && effect === 'HEAL' && player.hp >= player.maxHp) return '气血已满'
  if (player && effect === 'DUAL_RECOVERY' && player.hp >= player.maxHp && player.mp >= player.maxMp) return '气血与灵力已满'
  if (player && effect === 'RESTORE_MP' && player.mp >= player.maxMp) return '灵力已满'
  return actionBlockReason.value
}
function skillTitle(skill?: BattleSkill) {
  if (!skill) return '此槽尚未装配神通，可在功法神通页装配后用于下一场战斗。'
  return [skill.description, `第 ${skill.level ?? 1} 重 · 熟练度 ${skill.proficiency ?? 0}`, skill.mpCost + ' MP · 冷却 ' + skill.cooldown + ' 回合', skillReason(skill) || '可施展'].filter(Boolean).join(' · ')
}
function itemTitle(item?: BattleItem) {
  if (!item) return '行囊中暂无此类战斗丹药；获得后自动映射至此快捷位。'
  return [text(item.description), '库存 ' + itemStock(item) + ' 颗 · 本场已用 ' + item.used + '/' + item.combatUseLimit + ' 次', itemReason(item) || '可服用'].filter(Boolean).join(' · ')
}
function enterSlot(slot: string) {
  hoveredSlot.value = slot
  dismissedHoverSlot.value = isConsoleBusy.value ? slot : ''
}
function leaveSlot(slot: string) {
  if (hoveredSlot.value === slot) hoveredSlot.value = ''
  if (dismissedHoverSlot.value === slot) dismissedHoverSlot.value = ''
}
function releasePointerFocus(event?: MouseEvent) {
  if (!event || event.detail === 0 || !(event.currentTarget instanceof HTMLElement)) return
  dismissedHoverSlot.value = hoveredSlot.value
  event.currentTarget.blur()
  // Keep subsequent battle shortcuts inside the dialog after a pointer click.
  panel.value?.focus({ preventScroll: true })
}
function performSkill(skill?: BattleSkill, event?: MouseEvent) {
  releasePointerFocus(event)
  if (actionsReady.value && skill && !skillReason(skill)) castSkill(skill.code)
}
function performItem(item?: BattleItem, event?: MouseEvent) {
  releasePointerFocus(event)
  if (actionsReady.value && item && !itemReason(item)) useItem(item.itemId)
}
function performBasic(action: 'attack' | 'flee') { if (actionsReady.value) (action === 'attack' ? attack : flee)() }
function closePanel() { if (isDeath.value) return; closing = true; clearAnimations(); emit('close', snapshot.value ?? undefined) }
function focusScope() { return showResult.value ? resultSurface.value : panel.value }
function foreignDialog(target: HTMLElement) { return !!target.closest('[role="dialog"], [aria-modal="true"]') && !panel.value?.contains(target) }
function trapFocus(event: KeyboardEvent) {
  const scope = focusScope()
  const entries = Array.from(scope?.querySelectorAll<HTMLElement>('button:not(:disabled), select:not(:disabled), [href], [tabindex]:not([tabindex="-1"])') ?? [])
    .filter(entry => entry.tabIndex >= 0 && !entry.closest('[inert], [hidden]') && entry.getClientRects().length > 0)
  const first = entries[0], last = entries[entries.length - 1]
  if (!first || !last) { event.preventDefault(); scope?.focus(); return }
  const current = document.activeElement
  if (!scope?.contains(current) || current === scope || (event.shiftKey ? current === first : current === last)) {
    event.preventDefault(); (event.shiftKey ? last : first).focus()
  }
}
function keydown(event: KeyboardEvent) {
  if (!activePanel || closing || event.defaultPrevented || event.isComposing) return
  const target = event.target
  if (!(target instanceof HTMLElement) || foreignDialog(target)) return
  if (event.ctrlKey || event.altKey || event.metaKey) return
  const key = event.key.toLowerCase()
  if (key === 'tab') { trapFocus(event); return }
  if (event.repeat) return
  if (key === 'escape') {
    event.preventDefault()
    event.stopPropagation()
    if (pillboxOpen.value) toggleBox()
    else closePanel()
    return
  }
  if (!panel.value?.contains(target) || target.isContentEditable || target.closest('input, textarea, select, [role="textbox"]') || showResult.value) return
  if (key === 'b' && snapshot.value && !isFinished.value) { event.preventDefault(); toggleBox(); return }
  if (/^[1-4]$/.test(key)) { event.preventDefault(); performSkill(slots.value[Number(key) - 1]?.skill) }
  else if (['q', 'w', 'e'].includes(key)) { event.preventDefault(); performItem(pills.value[['q', 'w', 'e'].indexOf(key)]) }
  else if (key === 'a') { event.preventDefault(); performBasic('attack') }
  else if (key === 'r') { event.preventDefault(); performBasic('flee') }
}
function containFocus(event: FocusEvent) {
  const target = event.target
  if (!activePanel || closing || !(target instanceof HTMLElement) || foreignDialog(target)) return
  const scope = focusScope(); if (scope && !scope.contains(target)) scope.focus({ preventScroll: true })
}
function updateMotionPreference() {
  const reduce = preferences.reduceMotion || !!motionQuery?.matches
  if (reduce && !reducedMotion.value && isPresenting.value) clearAnimations()
  reducedMotion.value = reduce
}
watch(() => preferences.reduceMotion, updateMotionPreference)
function restoreFocus() {
  const candidates = [previousFocus, ...document.querySelectorAll<HTMLElement>('.main-stage button:not(:disabled), .main-stage a[href], .navigation a[aria-current="page"]')]
  const target = candidates.find(entry => entry?.isConnected && (entry.tabIndex >= 0 || entry.isContentEditable)
    && !entry.closest('[inert], [disabled]') && entry.getClientRects().length > 0)
  target?.focus({ preventScroll: true })
}
onMounted(() => {
  cleanupAudio = initializePixelAudio()
  activePanel = true
  previousFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null
  motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)'); updateMotionPreference()
  motionQuery.addEventListener('change', updateMotionPreference)
  focusScope()?.focus({ preventScroll: true })
  window.addEventListener('keydown', keydown); document.addEventListener('focusin', containFocus)
})
onBeforeUnmount(() => {
  activePanel = false; clearAnimations(); cleanupAudio?.(); motionQuery?.removeEventListener('change', updateMotionPreference)
  window.removeEventListener('keydown', keydown); document.removeEventListener('focusin', containFocus)
  void nextTick(restoreFocus)
})

defineExpose({ reconnect })
</script>
<template>
  <section :style="arenaBackground ? { backgroundImage: 'linear-gradient(#060c10ab,transparent 45%,#050a0ed6),url(' + JSON.stringify(arenaBackground) + ')' } : undefined" ref="panel" @click.capture="outsideBox" class="battle-panel" :class="{ 'reduce-motion': reducedMotion }" role="dialog" aria-modal="true" :aria-labelledby="showResult ? 'battle-result-title' : 'battle-title'" tabindex="-1" :aria-busy="isRecovering">
    <div v-if="!tribulationDeath" class="battle-content" :inert="showResult">
      <header class="battle-heading">
        <div><span class="eyebrow">望尘大陆 · 剑试山海</span><h1 id="battle-title">临阵斗法</h1></div>
        <span class="battle-rule-pill" :title="ruleText" tabindex="0">望尘法则 · 生死一瞬<span role="tooltip">{{ ruleText }}</span></span>
        <div class="battle-connection" role="status"><i :class="{ online: connection === 'connected' }" aria-hidden="true"></i>{{ isFinished ? '战局已结束' : connectionLabel }}<small v-if="snapshot">第 {{ snapshot.round }} 回合</small></div>
        <button v-if="!isDeath" type="button" class="text-button battle-close" title="收起战场（Esc），未结束的战斗可再次恢复" aria-label="收起战场（Esc）" @click="closePanel">收起 <span aria-hidden="true">×</span></button>
      </header>

      <div v-if="error" class="battle-notice" role="alert"><span>{{ error }}</span><button v-if="!isFinished && !sessionMissing" type="button" :disabled="isRecovering" @click="reconnect">重新连接</button><button v-else-if="sessionMissing" type="button" @click="closePanel">收剑离开</button></div>

      <template v-if="snapshot">
        <div class="battle-hud">
          <BattleUnitCard :unit="units!.player" />
          <PixelPanel class="battle-round">
            <small>斗法回合</small><strong>第 {{ snapshot.round }} 回合</strong>
            <div class="battle-order" aria-label="按身法排列；服药优先，实际动作顺序以战报为准"><template v-for="(unit, index) in orderedUnits" :key="unit.unitId"><span v-if="index" aria-hidden="true">›</span><img :src="battleAsset(unit.portrait, 'actors', unit.unitId === snapshot.player.unitId ? '青衫剑修.png' : '赤眼妖狼.png')" :alt="unit.name" :title="unit.name + ' · 身法 ' + unit.spd" /></template></div>
            <small>{{ isPresenting ? '战况反馈' : isFinished ? '战局已定' : '身法次序 · 服药优先' }}</small>
          </PixelPanel>
          <BattleUnitCard :unit="units!.enemy" enemy />
        </div>

        <div class="battle-arena" :class="[arenaShake, { 'hit-stop': playback?.hitStop }]" :data-phase="playback?.phase"
          :style="{ '--player-center': actorCenterY(snapshot.player.portrait), '--enemy-center': actorCenterY(snapshot.enemy.portrait) }">
          <span class="battle-arena-caption">{{ isFinished && !isPresenting ? resultTitle : '青锋出鞘 · 生死一瞬' }}</span>
          <div v-for="side in sides" :key="side" class="battle-actor" :class="['battle-actor-' + side, { casting: playback?.event.actor === side && playback.phase === 'CAST', releasing: playback?.event.actor === side && playback.phase === 'RELEASE' && playback.move.move === 'melee', 'impact-hold': playback?.event.actor === side && playback.hitStop && playback.move.move === 'melee', dodging: dodging === side, struck: struck === side, 'hit-flash': struck === side && hitFlash, heavy: playback?.move.shake === 'heavy' || playback?.move.shake === 'medium', dying: dying === side && !reducedMotion, 'flee-success': playback?.event.actor === side && playback.move.move === 'flee' && playback.phase !== 'CAST' && playback.event.fleeSuccess, 'flee-blocked': playback?.event.actor === side && playback.move.move === 'flee' && playback.phase === 'RELEASE' && !playback.event.fleeSuccess }]">
            <span v-if="side === 'player' && actionsReady" class="battle-turn-marker" aria-hidden="true">▼</span>
            <span v-if="units![side].shield > 0" class="battle-shield-aura" aria-hidden="true"><img :src="assetUrl('vfx/特效_护盾常驻.png')" alt="" /></span>
            <img v-if="dodging === side" class="battle-afterimage" aria-hidden="true" alt="" :src="battleAsset(snapshot[side].portrait, 'actors', side === 'player' ? '青衫剑修.png' : '赤眼妖狼.png')" />
            <img :src="battleAsset(snapshot[side].portrait, 'actors', side === 'player' ? '青衫剑修.png' : '赤眼妖狼.png')" :alt="snapshot[side].name" />
            <span class="battle-actor-name">{{ snapshot[side].name }}</span>
            <span v-for="entry in feedback.filter(value => value.side === side)" :key="entry.key" class="battle-float" :class="['float-' + entry.kind, { 'float-heavy': entry.heavy }]" :style="{ '--float-line': entry.line }" aria-hidden="true">{{ entry.label }}</span>
          </div>
          <BattleVfxLayer :playback="playback" />
        </div>

        <div class="battle-controls">
          <p class="battle-command-hint" role="status" aria-atomic="true">{{ commandHint }}</p>
          <div v-if="pillboxOpen" id="battle-pillbox" class="box-drawer" role="region" aria-label="随身丹匣">
            <img class="corner top-left" :src="assetUrl('icons/ornament-corner-fret.svg')" alt="" />
            <img class="corner top-right" :src="assetUrl('icons/ornament-corner-fret.svg')" alt="" />
            <header>
              <button v-for="(label, i) in ['全部', '恢复', '增益']" :key="label" :aria-pressed="pillFilter === i"
                @click="pillFilter = i; pinning = pillHint = ''">{{ label }}</button>
              <button aria-label="关闭丹匣" @click="toggleBox">×</button>
            </header>
            <div :key="pillFilter" class="box-grid">
              <div v-for="entry in boxItems" :key="entry.itemCode" class="box-cell"
                @contextmenu.prevent="pinning = entry.itemCode; pillHint = ''">
                <button class="box-dose" :title="itemTitle(entry)" :aria-disabled="!actionsReady || !!itemReason(entry)"
                  @click="takeFromBox(entry)">
                  <img :src="battleAsset(entry.icon, 'icons', '回春灵符.png')" alt="" />
                  <b>×{{ itemStock(entry) }}</b>{{ entry.name }}
                  <small>本场 {{ entry.used }}/{{ entry.combatUseLimit }}</small>
                </button>
                <div v-if="pinning === entry.itemCode" class="pin-keys">
                  <button v-for="(key, i) in potionKeys" :key="key" :aria-label="'设为 ' + key" @click="switchPotion(i,entry.itemCode)">{{ key }}</button>
                </div>
                <button v-else class="pin-trigger" @click="pinning = entry.itemCode; pillHint = ''">设为快捷</button>
              </div>
            </div>
            <p role="status">{{ !boxItems.length ? '暂无此类丹药' : pillHint || '点选服用 · 右键或点设为快捷分配丹位' }}</p>
          </div>

          <div class="battle-console" :class="{ 'is-busy': isConsoleBusy }" aria-label="古玉指令台">
            <PixelPanel class="battle-journal">
              <div class="battle-section-title"><h2 id="battle-journal-title">战报卷宗</h2><small>最近 {{ snapshot.recentLogs.length }} 条</small></div>
              <div ref="journal" class="battle-journal-entries" role="log" aria-labelledby="battle-journal-title" aria-live="polite" aria-relevant="additions" tabindex="0">
                <p v-if="!snapshot.recentLogs.length" class="muted">风过竹林，静候第一招。</p>
                <p v-for="(log, index) in snapshot.recentLogs" :key="log.round + '-' + index + '-' + log.text" :class="{ latest: log.round === snapshot.recentLogs[snapshot.recentLogs.length - 1]?.round, 'is-playing': log.round + ':' + log.text === activeLog }"><span>[{{ log.round }}]</span>{{ log.text }}</p>
              </div>
            </PixelPanel>

            <PixelPanel class="battle-skills">
              <div class="battle-section-title"><h2>神通</h2><small>四式 · 1 / 2 / 3 / 4</small></div>
              <div class="battle-skill-slots">
                <div v-for="entry in slots" :key="entry.slot" class="battle-slot-wrap" :class="{ 'is-hover-dismissed': dismissedHoverSlot === 'skill-' + entry.slot }" @pointerenter="enterSlot('skill-' + entry.slot)" @pointerleave="leaveSlot('skill-' + entry.slot)">
                  <button type="button" class="battle-slot" :class="{ 'is-empty': !entry.skill }" :aria-disabled="!actionsReady || !!skillReason(entry.skill)" :aria-label="'神通 ' + entry.slot + '：' + (entry.skill?.name ?? '待装配')" :aria-describedby="'battle-skill-info-' + entry.slot" :aria-keyshortcuts="String(entry.slot)" @click="performSkill(entry.skill, $event)">
                    <span class="battle-slot-art"><kbd>{{ entry.slot }}</kbd><img v-if="entry.skill" :src="battleAsset(entry.skill.icon, 'icons', '功法书卷.png')" alt="" /><span v-else class="battle-empty" aria-hidden="true">◇</span><small v-if="entry.skill" class="battle-mp-cost">{{ entry.skill.mpCost }} MP</small><span v-if="entry.skill && entry.skill.remainingCooldown > 0" class="battle-cooldown"><b>{{ entry.skill.remainingCooldown }}</b><small>回合 CD</small></span></span>
                    <strong>{{ entry.skill?.name ?? '待装配' }}</strong><small class="battle-slot-state">{{ entry.skill ? skillReason(entry.skill) || '可施展' : '空槽 · 可装配' }}</small>
                  </button>
                  <span :id="'battle-skill-info-' + entry.slot" class="battle-slot-tooltip" role="tooltip"><b>{{ entry.skill?.name ?? '神通 ' + entry.slot }}</b>{{ skillTitle(entry.skill) }}</span>
                </div>
              </div>
            </PixelPanel>

            <PixelPanel class="battle-potions">
              <div class="battle-section-title"><h2>丹药</h2><small>Q / W / E · B 丹匣</small></div>
              <div class="battle-potion-slots">
                <div v-for="(item, index) in pills" :key="potionKeys[index]" class="battle-slot-wrap" :class="{ 'is-hover-dismissed': dismissedHoverSlot === 'potion-' + index }" @pointerenter="enterSlot('potion-' + index)" @pointerleave="leaveSlot('potion-' + index)">
                  <button type="button" class="battle-slot" :class="{ 'is-empty': !item }" :aria-disabled="!actionsReady || !!itemReason(item)" :aria-label="'丹药 ' + potionKeys[index] + '：' + (item?.name ?? potionNames[index])" :aria-describedby="'battle-potion-info-' + index" :aria-keyshortcuts="potionKeys[index]" @click="performItem(item, $event)">
                    <span class="battle-slot-art"><kbd>{{ potionKeys[index] }}</kbd><img v-if="item" :src="battleAsset(item.icon, 'icons', '回春灵符.png')" alt="" /><span v-else class="battle-empty" aria-hidden="true">◇</span><small v-if="item" class="battle-quantity">×{{ itemStock(item) }}</small><span v-if="item && item.remainingCooldown > 0" class="battle-cooldown"><b>{{ item.remainingCooldown }}</b><small>回合 CD</small></span></span>
                    <strong>{{ item?.name ?? potionNames[index] }}</strong><small v-if="item" class="battle-slot-limit">本场余 {{ Math.max(0, item.combatUseLimit - item.used) }}/{{ item.combatUseLimit }} 次</small><small class="battle-slot-state">{{ item ? itemReason(item) || '可服用' : '行囊暂无' }}</small>
                  </button>
                  <span :id="'battle-potion-info-' + index" class="battle-slot-tooltip" role="tooltip"><b>{{ item?.name ?? potionNames[index] }}</b>{{ itemTitle(item) }}</span>
                </div>
                <div class="pillbox">
                  <button ref="pillboxToggle" type="button" class="box-toggle" aria-keyshortcuts="B"
                    aria-controls="battle-pillbox" :aria-expanded="pillboxOpen" @click="toggleBox">
                    <kbd>B</kbd><img :src="assetUrl('icons/hud-pillbox.svg')" width="28" height="28" alt="" />丹匣 <b>{{ stocked.length }}</b>
                  </button>
                </div>
              </div>
            </PixelPanel>

            <PixelPanel class="battle-basic-actions">
              <PixelButton type="button" tone="gold" :aria-disabled="!actionsReady" :title="actionBlockReason || '普攻不耗灵力'" aria-keyshortcuts="A" @click="performBasic('attack')"><span>普攻</span><kbd>A</kbd></PixelButton>
              <PixelButton type="button" :aria-disabled="!actionsReady" :title="actionBlockReason || '尝试脱离战斗，是否成功由战况决定'" aria-keyshortcuts="R" @click="performBasic('flee')"><span>逃跑</span><kbd>R</kbd></PixelButton>
              <small>{{ actionBlockReason || '普攻 · 零灵耗' }}</small>

            </PixelPanel>
          </div>
        </div>
      </template>

      <PixelPanel v-else class="battle-loading"><span class="eyebrow">山海传音</span><h2>{{ sessionMissing ? '当前已无战局' : '正在寻回战况' }}</h2><p>{{ error || '正在连接战场并恢复气血、灵力与最近战报。' }}</p><PixelButton v-if="!isRecovering && !sessionMissing" type="button" @click="reconnect">重新连接</PixelButton><button type="button" class="text-button" @click="closePanel">收剑离开</button></PixelPanel>
    </div>

    <div v-if="showResult && snapshot" class="battle-result-shade">
      <div ref="resultSurface" class="battle-result-surface" role="region" aria-labelledby="battle-result-title" aria-describedby="battle-result-description" tabindex="-1">
        <PixelPanel class="battle-result" :class="{ 'battle-death': isDeath, 'battle-saved': substituteSaved }" variant="scroll">
          <img v-if="substituteSaved" :src="assetUrl('icons/替劫灵偶.png')" width="48" height="48" alt="替劫灵偶" />
          <span v-else class="eyebrow">{{ isDeath ? '仙途终章 · 永久销号' : snapshot.status === 'VICTORY' ? '凯旋 · 机缘已结算' : '归途 · 斗法终了' }}</span><h2 id="battle-result-title">{{ resultTitle }}</h2><p id="battle-result-description">{{ resultDescription }}</p>
          <template v-if="isDeath">
            <dl class="death-summary"><div><dt>陨落道号</dt><dd>{{ snapshot.deathSummary?.daoName || snapshot.player.name }}</dd></div><div><dt>最终境界</dt><dd>{{ snapshot.deathSummary?.realmName || '境界未详' }}</dd></div>
              <template v-if="tribulationDeath">
                <div><dt>所渡天劫</dt><dd>{{ snapshot.deathSummary?.tribulationName ?? '天劫' }}</dd></div>
                <div><dt>已渡天雷</dt><dd>{{ snapshot.deathSummary?.wavesSurvived ?? '未知' }} / {{ snapshot.deathSummary?.totalWaves ?? '未知' }} 道</dd></div>
              </template>
              <template v-else><div><dt>战死之地</dt><dd>{{ snapshot.deathSummary?.regionName || '地区未详' }}</dd></div><div><dt>致命妖兽</dt><dd>{{ snapshot.deathSummary?.killerName || snapshot.enemy.name }}</dd></div></template>
              <div><dt>陨落时辰</dt><dd>{{ deathTime }}</dd></div></dl>
            <p v-if="snapshot.deathSummaryIncomplete" class="death-incomplete">销号已确认，但完整终章未送达。以上尽量保留最后已知信息；未知的陨落时辰和战况不作推测。</p>
            <div v-if="!tribulationDeath" class="death-last-logs"><h3>最后战报</h3><p v-for="(log, index) in snapshot.recentLogs.slice(-6)" :key="index">[{{ log.round }}] {{ log.text }}</p><p v-if="!snapshot.recentLogs.length">最终战报未送达。</p></div>
            <PixelButton type="button" tone="gold" @click="emit('reincarnate')">轮回重修（重新注册）</PixelButton>
          </template>
          <div v-if="!isDeath && snapshot.rewards" class="battle-rewards"><span>修为 <b>{{ signed(snapshot.rewards.exp) }}</b></span><span>灵石 <b>{{ signed(snapshot.rewards.spiritStones) }}</b></span></div>
          <ul v-if="!isDeath && snapshot.rewards?.items.length" class="battle-loot"><li v-for="(item, index) in snapshot.rewards.items" :key="index"><img :src="battleAsset(item.icon, 'icons', '储物袋.png')" alt="" /><span>{{ item.name ?? item.itemCode ?? '机缘所得' }}<template v-if="item.quantity != null"> ×{{ item.quantity }}</template></span></li></ul>
          <p v-for="entry in isDeath ? [] : proficiency" :key="entry" class="battle-proficiency">熟练度 · {{ entry }}</p>
          <PixelButton v-if="!isDeath" type="button" tone="gold" @click="closePanel">{{ substituteSaved ? '暂避锋芒 · 返回山海' : '收剑离开' }}</PixelButton>
        </PixelPanel>
      </div>
    </div>
  </section>
</template>

<style scoped src="./battle.css"></style>
