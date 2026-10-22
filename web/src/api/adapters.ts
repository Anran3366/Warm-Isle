import type { StatusResp } from './types'

/**
 * 后端 /api/status 目前有两种形态：
 * - 契约形态：{ bot, today, persona, memory }
 * - 内部形态：{ connected, todayMessages, persona(string), memory{...}, usage{...}, uptimeSeconds }
 * 这里统一转成前端契约形态，兼容后端分批改造。
 */
export interface BackendStatus {
  ok?: boolean
  connected?: boolean
  selfId?: number
  todayMessages?: number
  activeUsers?: number
  model?: string
  persona?: string | { id?: string; name?: string } | null
  memory?: {
    messagesTotal?: number
    messagesToday?: number
    users?: number
    factsActive?: number
    facts?: number
    pending?: number
    lastExtractedAt?: string | null
  }
  usage?: { todayTokens?: number; todayCostCny?: number }
  uptimeSeconds?: number
}

export function normalizeStatus(raw: unknown): StatusResp {
  const value = raw as Record<string, any> | null | undefined

  // 已经是契约形态就直接用
  if (value && typeof value === 'object' && value.bot && typeof value.bot === 'object') {
    return value as StatusResp
  }

  const data = (value ?? {}) as BackendStatus
  const memory = data.memory ?? {}

  let persona: { id: string; name: string } | null = null
  if (typeof data.persona === 'string' && data.persona.trim()) {
    persona = { id: 'current', name: data.persona }
  } else if (data.persona && typeof data.persona === 'object' && data.persona.name) {
    persona = { id: String(data.persona.id ?? 'current'), name: data.persona.name }
  }

  return {
    bot: {
      online: Boolean(data.connected),
      napcat: Boolean(data.connected),
      uptimeSec: Number(data.uptimeSeconds ?? 0)
    },
    today: {
      messages: Number(memory.messagesToday ?? data.todayMessages ?? 0),
      cost: Number(data.usage?.todayCostCny ?? 0),
      tokens: Number(data.usage?.todayTokens ?? 0)
    },
    persona,
    memory: {
      facts: Number(memory.factsActive ?? memory.facts ?? 0),
      pending: Number(memory.pending ?? 0),
      lastExtractedAt: memory.lastExtractedAt ?? null
    }
  }
}
