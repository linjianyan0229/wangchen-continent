import { ref } from 'vue'
import { api } from '../api'
import type { ApiSchema } from '../api/contracts'
import type { OwnedItem } from '../types'

type MarketPrice = Required<ApiSchema<'MarketPrice'>>

export function canList(item: OwnedItem) {
  return item.status === 'BAG' && item.quantity > 0 && (item.category !== 'EQUIP' || item.quantity === 1)
    && item.extraData?.pendingAffixes == null
}

export function useMarketPrices() {
  const prices = ref<MarketPrice[]>([])
  const pricing = ref(false), priceError = ref(false)
  async function reloadPrices() {
    if (pricing.value) return
    pricing.value = true
    priceError.value = false
    try {
      prices.value = await api<MarketPrice[]>('/market/prices')
    } catch {
      prices.value = []
      priceError.value = true
    } finally {
      pricing.value = false
    }
  }
  return { prices, pricing, priceError, reloadPrices }
}
