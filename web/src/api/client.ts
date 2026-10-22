import { mockFor } from '@/mock'

/** 默认走 Mock；联调时在 .env.local 里设 VITE_USE_MOCK=false */
const USE_MOCK = (import.meta.env.VITE_USE_MOCK ?? 'true') !== 'false'

export class ApiError extends Error {
  code: string
  traceId?: string
  constructor(code: string, message: string, traceId?: string) {
    super(message)
    this.code = code
    this.traceId = traceId
  }
}

export interface ApiOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE'
  body?: unknown
  formData?: FormData
}

export async function api<T>(path: string, options: ApiOptions = {}): Promise<T> {
  const { method = 'GET', body, formData } = options

  if (USE_MOCK) {
    // 模拟网络延迟，让加载态能看出来
    await new Promise((r) => setTimeout(r, 180 + Math.random() * 220))
    return mockFor<T>(path, method, body)
  }

  const init: RequestInit = { method, credentials: 'include', headers: {} }
  if (formData) {
    init.body = formData
  } else if (body !== undefined) {
    init.headers = { 'Content-Type': 'application/json' }
    init.body = JSON.stringify(body)
  }

  const res = await fetch(`/api${path}`, init)
  if (!res.ok) {
    let payload: any = {}
    try { payload = await res.json() } catch { /* ignore */ }
    throw new ApiError(payload.code ?? `HTTP_${res.status}`, payload.message ?? res.statusText, payload.traceId)
  }
  if (res.status === 204) return undefined as T
  return (await res.json()) as T
}

export const isMock = (): boolean => USE_MOCK
