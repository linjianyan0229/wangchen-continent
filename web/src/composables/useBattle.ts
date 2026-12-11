import { computed, onBeforeUnmount, onMounted, readonly, ref, shallowRef, toValue, watch } from 'vue'
import type { MaybeRefOrGetter } from 'vue'
import type { BattleAction, BattleActionType, BattleConnection, BattleEnvelope, BattleItem, BattleSkill, BattleSnapshot } from '../types/battle'
import { normalizeBattle, record, text, unwrapBattle } from '../components/battle/battleSnapshot'
import { gameRequestId, gameSocket, isAuthError } from '../services/gameSocket'
import { hasPlayerDied, isDeathSnapshot, playerDeath } from '../services/playerDeath'

export interface UseBattleOptions {
  battleId: MaybeRefOrGetter<string>
  initialSnapshot?: MaybeRefOrGetter<unknown>
  onFinished?: (snapshot: BattleSnapshot) => void
}

/** Reuses the shell socket. Server snapshots are authoritative; actions are never replayed. */
export function useBattle(options: UseBattleOptions) {
  const id = () => String(toValue(options.battleId) ?? '')
  const initial = () => toValue(options.initialSnapshot)
  const snapshot = shallowRef<BattleSnapshot | null>(normalizeBattle(initial(), id()))
  const connection = ref<BattleConnection>('idle')
  const isAwaitingTurn = ref(false)
  const isRecovering = ref(false)
  const synchronized = ref(false)
  const sessionMissing = ref(false)
  const error = ref('')
  const isFinished = computed(() => !!snapshot.value && snapshot.value.status !== 'ACTIVE')
  const canAct = computed(() => connection.value === 'connected' && synchronized.value && !!snapshot.value
    && !isFinished.value && !isAwaitingTurn.value && !isRecovering.value && !sessionMissing.value)
  let actionTimer: ReturnType<typeof setTimeout> | undefined
  let recoveryAbort: AbortController | null = null
  let recovery: Promise<void> | null = null
  let pending: { reqId: string; revision: number } | null = null
  let mounted = false
  let disposed = false
  let generation = 0
  let updateSerial = 0
  let finishedId = ''
  let unsubscribe: (() => void) | undefined
  let unsubscribeStatus: (() => void) | undefined

  function token(): string {
    try { return window.localStorage.getItem('wangchen-token') ?? '' } catch { return '' }
  }
  function clearPending() {
    clearTimeout(actionTimer)
    pending = null
    isAwaitingTurn.value = false
  }
  function stopTransport() {
    generation++
    clearTimeout(actionTimer)
    recoveryAbort?.abort()
    recoveryAbort = null
    recovery = null
    isRecovering.value = false
  }
  function notifyFinished() {
    const state = snapshot.value
    if (!state || state.status === 'ACTIVE' || finishedId === state.battleId) return
    finishedId = state.battleId
    clearPending()
    stopTransport()
    connection.value = 'closed'
    options.onFinished?.(state)
  }
  function accept(input: unknown, acknowledge = false): boolean {
    const next = normalizeBattle(input, id(), snapshot.value)
    if (!next) return false
    const current = snapshot.value
    if (current && isDeathSnapshot(current) && !isDeathSnapshot(next)) return false
    if (current && next.revision < current.revision && !isDeathSnapshot(next)) return false
    if (current && current.status !== 'ACTIVE' && next.status === 'ACTIVE') return false
    if (!current || next.revision > current.revision || isDeathSnapshot(next)) snapshot.value = next
    updateSerial++
    sessionMissing.value = false
    if (acknowledge && (!pending || next.revision > pending.revision)) {
      clearPending()
      error.value = ''
    }
    notifyFinished()
    return true
  }

  async function recoverCurrent(preserveError = false): Promise<void> {
    if (disposed || isFinished.value || hasPlayerDied() || gameSocket.status.value === 'unauthenticated') return
    if (recovery) return recovery
    const sessionToken = token()
    if (!sessionToken) {
      connection.value = 'unauthenticated'
      error.value = '会话已失效，请重新登录后返回战局。'
      return
    }
    const epoch = generation
    const serialAtStart = updateSerial
    const controller = new AbortController()
    recoveryAbort = controller
    const timeout = setTimeout(() => controller.abort(), 10000)
    isRecovering.value = true
    const task = (async () => {
      try {
        const response = await fetch('/api/battle/current', {
          method: 'GET', headers: { satoken: sessionToken, Accept: 'application/json' },
          cache: 'no-store', signal: controller.signal,
        })
        const body: unknown = await response.json()
        if (disposed || hasPlayerDied() || epoch !== generation) return
        const envelope = record(body)
        if (!response.ok || (envelope.code != null && envelope.code !== 0)) {
          if (isAuthError(response.status) || isAuthError(envelope.code)) {
            error.value = text(envelope.message, '会话已失效，请重新登录后返回战局。')
            stopTransport()
            gameSocket.revoke()
            connection.value = 'unauthenticated'
          }
          throw new Error(text(envelope.message, '战局恢复失败，请重试。'))
        }
        const raw = unwrapBattle(body)
        // A push received during this GET is newer evidence than a null/old REST reply.
        if (!raw) {
          const result = 'data' in envelope ? envelope.data : 'payload' in envelope ? envelope.payload : body
          if (result !== null) throw new Error('暂未收到完整战局，请重试恢复。')
          if (updateSerial !== serialAtStart) return
          sessionMissing.value = true
          synchronized.value = false
          clearPending()
          error.value = '当前已无进行中的战局，可收剑离开。'
          return
        }
        if (raw.battleId != null && String(raw.battleId) !== id()) {
          throw new Error('当前战局已变更，请返回历练重新进入。')
        }
        const restored = normalizeBattle(raw, id(), snapshot.value)
        if (!restored) throw new Error('暂未收到完整战局，请重试恢复。')
        restored.recentLogs = restored.recentLogs.slice(-20)
        accept(restored)
        synchronized.value = true
        clearPending()
        if (!preserveError) error.value = ''
      } catch (cause) {
        if (disposed || hasPlayerDied() || epoch !== generation) return
        error.value = controller.signal.aborted ? '战局恢复超时，请重试连接。'
          : cause instanceof Error ? cause.message : '暂时无法恢复战局，请重试。'
      } finally {
        clearTimeout(timeout)
        if (epoch === generation) {
          isRecovering.value = false
          recoveryAbort = null
          recovery = null
        }
      }
    })()
    recovery = task
    return task
  }

  function receive(raw: unknown) {
    if (hasPlayerDied() && isDeathSnapshot(snapshot.value)) return
    let message: unknown
    try { message = typeof raw === 'string' ? JSON.parse(raw) : raw } catch { return }
    const envelope = record(message)
    const type = text(envelope.type)
    if (type === 'PONG') return
    if (type === 'BATTLE_UPDATE') {
      const body = unwrapBattle(message)
      if (!body || (body.battleId != null && String(body.battleId) !== id())) return
      if (accept(body, true)) synchronized.value = true
      return
    }
    if (type !== 'ERROR') return
    const body = record(envelope.payload ?? envelope)
    const reqId = text(envelope.reqId, text(body.reqId))
    if ((body.battleId != null && String(body.battleId) !== id()) || (reqId && reqId !== pending?.reqId)) return
    if (isAuthError(body.code)) {
      error.value = text(body.message, '会话已失效，请重新登录后返回战局。')
      clearPending()
      synchronized.value = false
      stopTransport()
      gameSocket.revoke()
      connection.value = 'unauthenticated'
      return
    }
    error.value = text(body.message, '指令未能执行，正在同步战局。')
    synchronized.value = false
    clearPending()
    void recoverCurrent(true)
  }
  function connect() {
    if (disposed || !mounted || isFinished.value || hasPlayerDied() || !id()) return
    connection.value = gameSocket.status.value
    if (connection.value === 'connected') void recoverCurrent()
    else if (connection.value === 'unauthenticated') error.value = '会话已失效，请重新登录后返回战局。'
    else gameSocket.reconnect()
  }
  function reconnect() {
    if (disposed || isFinished.value || hasPlayerDied()) return
    stopTransport()
    synchronized.value = false
    connect()
  }
  function sendAction(actionType: BattleActionType, fields: Pick<BattleAction, 'skillCode' | 'itemId' | 'targetUnitId'> = {}): boolean {
    const state = snapshot.value
    if (!canAct.value || !state) return false
    const reqId = gameRequestId('battle')
    const message: BattleEnvelope<BattleAction> = {
      type: 'BATTLE_ACTION', reqId, ts: Date.now(),
      payload: { ...fields, battleId: state.battleId, expectedRevision: state.revision, actionType },
    }
    pending = { reqId, revision: state.revision }
    isAwaitingTurn.value = true
    error.value = ''
    if (!gameSocket.send(message)) {
      error.value = '指令发送中断，正在恢复战局。'
      reconnect()
      return false
    }
    actionTimer = setTimeout(() => {
      error.value = '战况回传超时，正在恢复战局。'
      reconnect()
    }, 12000)
    return true
  }
  function skillDisabledReason(skill?: BattleSkill): string {
    if (!skill) return '此槽尚未装配神通'
    if (skill.remainingCooldown > 0) return '冷却剩余 ' + skill.remainingCooldown + ' 回合'
    if ((snapshot.value?.player.mp ?? 0) < skill.mpCost) return '灵力不足'
    return ''
  }
  function itemDisabledReason(item?: BattleItem): string {
    if (!item) return '行囊中暂无丹药'
    if (item.quantity <= 0) return '丹药已耗尽'
    if (item.used >= item.combatUseLimit) return '本场使用次数已耗尽'
    if (item.remainingCooldown > 0) return '冷却剩余 ' + item.remainingCooldown + ' 回合'
    return ''
  }
  function castSkill(code: string): boolean {
    const skill = snapshot.value?.skills.find(entry => entry.code === code)
    return !!skill && !skillDisabledReason(skill) && sendAction('CAST_SKILL', { skillCode: code })
  }
  function useItem(itemId: number | string): boolean {
    const integerId = Number(itemId)
    if (!Number.isSafeInteger(integerId) || integerId <= 0) return false
    const item = snapshot.value?.items.find(entry => entry.itemId === integerId)
    return !!item && !itemDisabledReason(item) && sendAction('USE_ITEM', { itemId: item.itemId })
  }
  watch(() => id(), () => {
    stopTransport()
    clearPending()
    snapshot.value = normalizeBattle(initial(), id())
    error.value = ''
    sessionMissing.value = false
    synchronized.value = false
    finishedId = ''
    updateSerial = 0
    if (mounted) { notifyFinished(); connect() }
  })
  watch(initial, value => { accept(value) }, { deep: true })
  watch(playerDeath, state => { if (state?.battleId === id()) accept(state, true) }, { flush: 'sync' })
  onMounted(() => {
    mounted = true
    unsubscribe = gameSocket.subscribe(receive)
    unsubscribeStatus = gameSocket.onStatusChange(state => {
      if (disposed || isFinished.value) return
      stopTransport()
      synchronized.value = false
      connection.value = state
      if (state === 'connected') void recoverCurrent()
      if (state === 'unauthenticated') {
        clearPending()
        error.value = '会话已失效，请重新登录后返回战局。'
      }
    })
    notifyFinished()
    connect()
  })
  onBeforeUnmount(() => {
    disposed = true
    mounted = false
    stopTransport()
    clearPending()
    connection.value = 'closed'
    unsubscribe?.()
    unsubscribeStatus?.()
  })

  return {
    snapshot: computed(() => snapshot.value), connection: readonly(connection), error: readonly(error),
    isAwaitingTurn: readonly(isAwaitingTurn), isRecovering: readonly(isRecovering),
    sessionMissing: readonly(sessionMissing), isFinished, canAct,
    attack: () => sendAction('ATTACK'), flee: () => sendAction('FLEE'), castSkill, useItem,
    skillDisabledReason, itemDisabledReason, recoverCurrent, reconnect,
  }
}
