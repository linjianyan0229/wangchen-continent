import type { ApiArguments, ApiEnvelope } from './api/contracts'

export class ApiError extends Error {
  constructor(public status: number, public code: number, message: string) { super(message) }
}
export async function api<T = unknown>(...[path, body]: ApiArguments): Promise<T> {
  const token = localStorage.getItem('wangchen-token')
  let response: Response
  try {
    response = await fetch(`/api${path}`, {
      method: body === undefined ? 'GET' : 'POST',
      headers: { 'Content-Type': 'application/json', ...(token ? { satoken: token } : {}) },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    })
  } catch { throw new Error('暂时无法连接山门，请稍后重试。') }
  const data: ApiEnvelope<T> | null = await response.json().catch(() => null)
  if (!response.ok || !data || data.code !== 0) {
    throw new ApiError(response.status, data?.code ?? response.status, data?.message ?? '请求未能完成，请稍后重试。')
  }
  return data.data as T
}
