import { describe, it, expect } from 'vitest'
import { normalizeStatus } from './adapters'

describe('normalizeStatus', () => {
  it('keeps the contract shape unchanged', () => {
    const contract = {
      bot: { online: true, napcat: true, uptimeSec: 120 },
      today: { messages: 7, cost: 0.2, tokens: 900 },
      persona: { id: 'p1', name: '小满' },
      memory: { facts: 3, pending: 1, lastExtractedAt: '2026-10-22T12:00:00+08:00' }
    }
    expect(normalizeStatus(contract)).toEqual(contract)
  })

  it('maps the backend internal shape', () => {
    const result = normalizeStatus({
      connected: true,
      todayMessages: 2,
      persona: '小满',
      memory: { messagesToday: 20, factsActive: 3 },
      usage: { todayTokens: 4923, todayCostCny: 0.31 },
      uptimeSeconds: 86400
    })
    expect(result).toEqual({
      bot: { online: true, napcat: true, uptimeSec: 86400 },
      today: { messages: 20, cost: 0.31, tokens: 4923 },
      persona: { id: 'current', name: '小满' },
      memory: { facts: 3, pending: 0, lastExtractedAt: null }
    })
  })

  it('handles missing fields with safe defaults', () => {
    expect(normalizeStatus({})).toEqual({
      bot: { online: false, napcat: false, uptimeSec: 0 },
      today: { messages: 0, cost: 0, tokens: 0 },
      persona: null,
      memory: { facts: 0, pending: 0, lastExtractedAt: null }
    })
  })
})
