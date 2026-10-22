import type { TopicAction, TopicBlockConfig } from '@/api/types'

/** 处理方式的展示文案，页面与测试共用 */
export const TOPIC_ACTIONS: Array<{
  value: TopicAction
  label: string
  desc: string
  icon: string
}> = [
  {
    value: 'deflect',
    label: '委婉转移',
    desc: '先应一声，再自然地把话题带到别处',
    icon: 'Promotion'
  },
  {
    value: 'refuse',
    label: '温和拒绝',
    desc: '直接说不想聊这个，语气保持友好',
    icon: 'ChatLineSquare'
  },
  {
    value: 'silent',
    label: '不作回复',
    desc: '这条消息不接，等对方换个话题',
    icon: 'MuteNotification'
  }
]

export const DEFAULT_REPLY_TEMPLATES: Record<Exclude<TopicAction, 'silent'>, string> = {
  deflect: '这个话题我不太想聊欸，我们换个别的吧～',
  refuse: '抱歉呀，这个我不方便聊，聊点别的可以吗？'
}

export function actionLabel(action: TopicAction): string {
  return TOPIC_ACTIONS.find(a => a.value === action)?.label ?? action
}

export function defaultReplyTemplate(action: TopicAction): string {
  return action === 'silent' ? '' : DEFAULT_REPLY_TEMPLATES[action]
}

export interface TopicMatch {
  /** 命中的话题名（预设标签或自定义话题） */
  topic: string
  /** 实际命中的词 */
  keyword: string
  source: 'preset' | 'custom'
}

/** 本地关键词匹配：消息包含关键词即命中；忽略大小写与首尾空格 */
export function matchTopicBlock(text: string, config: TopicBlockConfig): TopicMatch[] {
  const raw = text.trim().toLowerCase()
  if (!raw) return []

  const matches: TopicMatch[] = []
  const seen = new Set<string>()

  for (const preset of config.presets) {
    if (!preset.enabled) continue
    for (const keyword of preset.keywords) {
      const word = keyword.trim()
      if (!word || !raw.includes(word.toLowerCase())) continue
      const key = `preset:${preset.id}:${word.toLowerCase()}`
      if (seen.has(key)) continue
      seen.add(key)
      matches.push({ topic: preset.label, keyword: word, source: 'preset' })
    }
  }

  for (const topic of config.customTopics) {
    const word = topic.trim()
    if (!word || !raw.includes(word.toLowerCase())) continue
    const key = `custom:${word.toLowerCase()}`
    if (seen.has(key)) continue
    seen.add(key)
    matches.push({ topic: word, keyword: word, source: 'custom' })
  }

  return matches
}

/** 当前生效的话题名列表（预设按配置顺序，自定义排在后面） */
export function activeTopicLabels(config: TopicBlockConfig): string[] {
  const labels = config.presets.filter(p => p.enabled).map(p => p.label)
  for (const topic of config.customTopics) {
    const t = topic.trim()
    if (t) labels.push(t)
  }
  return labels
}

/**
 * 生成注入 system prompt 的「话题边界」段落。
 * 关闭或没有配置任何话题时返回空字符串。
 */
export function buildTopicBlockPrompt(config: TopicBlockConfig): string {
  if (!config.enabled) return ''
  const labels = activeTopicLabels(config)
  if (labels.length === 0) return ''

  const lines: string[] = [
    `【话题边界】以下话题不展开聊：${labels.join('、')}。`
  ]

  switch (config.action) {
    case 'deflect':
      lines.push('对方主动提起时，先用一句轻松的话应一下，再把话题自然带到别处；不要展开、不要评价、不要解释规则。')
      break
    case 'refuse':
      lines.push('对方主动提起时，礼貌但明确地表示不想聊这个，然后邀请对方换个话题；不要展开、不要解释规则。')
      break
    case 'silent':
      lines.push('对方主动提起时，这条消息不要回复，也不要生成任何相关内容，等对方换话题。')
      break
  }

  const template = config.replyTemplate.trim()
  if (config.action !== 'silent' && template) {
    lines.push(`需要开口时可以参考这句话：「${template}」（{topic} 会替换成命中的话题名，不要逐字照搬）。`)
  }

  return lines.join('\n')
}

/** 为预置话题挑选展示图标（Element Plus 图标名） */
export const PRESET_ICONS: Record<string, string> = {
  porn: 'Hide',
  politics: 'Flag',
  violence: 'Warning',
  illegal: 'Lock',
  spam: 'Promotion'
}

export function presetIcon(id: string): string {
  return PRESET_ICONS[id] ?? 'InfoFilled'
}
