import { readToken } from './services/authSession'
import type { ApiArguments, ApiEnvelope } from './api/contracts'
import { capturePlayerDeath, hasPlayerDied, isDeathSnapshot } from './services/playerDeath'

export class ApiError extends Error {
  constructor(public status: number, public code: number, message: string) { super(message) }
}
export async function api<T = unknown>(...[path, body, method]: ApiArguments): Promise<T> {
  const token = readToken()
  if (hasPlayerDied() && !path.startsWith('/auth/')) throw new ApiError(401, 401, '此世仙途已终，请轮回重修。')
  let response: Response
  try {
    response = await fetch(`/api${path}`, {
      redirect: 'error',
      method: method ?? (body === undefined ? 'GET' : 'POST'),
      headers: { 'Content-Type': 'application/json', ...(token ? { satoken: token } : {}) },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    })
  } catch { throw new Error('暂时无法连接山门，请稍后重试。') }
  const data: ApiEnvelope<T> | null = await response.json().catch(() => null)
  if (response.ok && data?.code === 0 && data.data && typeof data.data === 'object' && 'accountDeleted' in data.data && isDeathSnapshot({ ...data.data, status: 'DEFEAT' })) {
    capturePlayerDeath({ ...data.data, status: 'DEFEAT' })
    return data.data as T
  }
  if (hasPlayerDied() || token !== readToken()) throw new ApiError(401, 401, '此段仙缘已结束。')
  if (!response.ok || !data || data.code !== 0) {
    throw new ApiError(response.status, data?.code ?? response.status, data?.message ?? '请求未能完成，请稍后重试。')
  }
  return data.data as T
}
