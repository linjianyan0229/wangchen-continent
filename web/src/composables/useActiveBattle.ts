import { inject, provide } from 'vue'
import type { ComputedRef, InjectionKey } from 'vue'

export interface ActiveBattleContext {
  readonly inActiveBattle: ComputedRef<boolean>
  readonly reopenBattle: () => void
}

const activeBattleKey: InjectionKey<ActiveBattleContext> = Symbol('active-battle')

export function provideActiveBattle(context: ActiveBattleContext) {
  provide(activeBattleKey, context)
}

export function useActiveBattle(): ActiveBattleContext {
  const context = inject(activeBattleKey)
  if (!context) throw new Error('活跃战局接口必须由 GameShell 提供。')
  return context
}
