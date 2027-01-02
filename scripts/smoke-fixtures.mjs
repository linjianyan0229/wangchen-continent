import assert from 'node:assert/strict'

// Reserve the two starter breakthroughs independently of random exploration loot.
export const starterResources = { exp: 1000, spiritStones: 10 }

export function smokeChoice(event) {
  const eventCode = event.eventCode || event.code
  const free = event.choices.find(choice => (choice.costStones ?? 0) === 0)
  assert(free, `No free choice for smoke event ${eventCode}`)
  return { eventCode, choiceCode: free.code }
}
