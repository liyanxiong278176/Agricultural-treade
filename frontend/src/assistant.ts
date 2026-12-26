import {apiResponse} from './data'
import {readServerSentEvents} from './vendor/chat-demo/sse'

export type AssistantSource = {
  page: string
  label: string
  scope: string
  workerId?: string
  productId?: string
  customerId?: string
  recordId?: string
  kind?: string
  month?: string
  date?: string
  from?: string
  to?: string
  search?: string
}

export type AssistantMessage = {
  turnId: string
  number: number
  speaker: 'user' | 'assistant'
  content: string
  status: 'DONE' | 'STOPPED' | 'INTERRUPTED' | 'FAILED'
  sources: AssistantSource[]
  parentTurnId?: string
  thinking?: string
  webSources?: WebSource[]
  attachments?: AssistantAttachment[]
  options?: {thinking?: boolean; search?: boolean; searchQuery?: string}
}
export type WebSource = {title: string; url: string; snippet: string}
export type AssistantAttachment = {id: string; name: string; media_type: string; byte_size: number}
export type AssistantBranch = {turnId: string; parentTurnId: string; content: string}
export type TurnOptions = {parentTurnId?: string; attachmentIds?: string[]; thinking?: boolean; search?: boolean; searchQuery?: string}

export type Conversation = {id: string; title: string; updated_at: string}
export type ConversationDetail = {conversation: Conversation; messages: AssistantMessage[]; generating: boolean; branches?: AssistantBranch[]}
export type AssistantEvent =
  | {type: 'status' | 'error'; message: string}
  | {type: 'delta' | 'thinking'; text: string}
  | {type: 'webSources'; sources: WebSource[]}
  | {type: 'reset'}
  | {type: 'done'; content: string; status: AssistantMessage['status']; sources: AssistantSource[]; webSources?: WebSource[]; thinking?: string}

export async function* assistantEvents(path: string, turnId: string, text: string, signal: AbortSignal, options: TurnOptions = {}) {
  const response = await apiResponse(path, {
    method: 'POST', body: JSON.stringify({turnId, text, ...options}), signal,
    headers: {Accept: 'text/event-stream, application/json'},
  })
  if (!response.body || !response.headers.get('Content-Type')?.startsWith('text/event-stream')) {
    throw new Error('未收到经营助手的流式回复')
  }
  for await (const {event, data} of readServerSentEvents(response.body, signal)) {
    if (['status', 'error', 'delta', 'thinking', 'webSources', 'reset', 'done'].includes(event)) {
      yield {...JSON.parse(data), type: event} as AssistantEvent
    }
  }
}

export const attachmentAccept = '.png,.jpg,.jpeg,.gif,.webp,.pdf,.xls,.xlsx,.csv,.doc,.docx'
export function attachmentError(files: Pick<File, 'name' | 'size'>[], count: number) {
  if (files.length + count > 50) return '每条消息最多添加 50 个附件'
  for (const file of files) {
    const ext = file.name.split('.').pop()?.toLowerCase() ?? ''
    if (!attachmentAccept.split(',').includes('.' + ext)) return '仅支持图片、PDF、Excel、CSV 和 Word'
    const limit = ['xls', 'xlsx', 'csv'].includes(ext) ? 32 : 64
    if (!file.size || file.size > limit * 1024 * 1024) return `${file.name} 为空或超过 ${limit} MiB`
  }
  return ''
}
export function safeWebUrl(url: string) {
  try { const parsed = new URL(url); return ['http:', 'https:'].includes(parsed.protocol) && !parsed.username && !parsed.password }
  catch { return false }
}

export function sourcePeriod(source: AssistantSource) {
  if (source.date) return source.date
  if (source.month) return source.month
  if (source.from && source.to) return `${source.from} 至 ${source.to}`
  if (source.from) return `${source.from} 起`
  if (source.to) return `截至 ${source.to}`
  return ''
}
