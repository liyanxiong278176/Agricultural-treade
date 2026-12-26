<script setup lang="ts">
import {assistantFilters} from '../ui'
import {ledgerTheme,preferences} from '../theme'
import {computed, nextTick, onBeforeUnmount, onMounted, ref, watch} from 'vue'
import {ArrowLeft, ArrowUp, LogOut, PanelLeft, Plus, Settings, Square, Trash2, X, Copy, Check, Pencil, RotateCw, ChevronLeft, ChevronRight, Globe, Brain, Paperclip, FileText, Ellipsis, ArrowDown, Palette} from 'lucide-vue-next'
import {renderAssistantMarkdown, renderAssistantCharts} from '../assistant-markdown'
import {api, apiResponse, online, reachable, session} from '../data'
import {assistantEvents, sourcePeriod, attachmentAccept, attachmentError, safeWebUrl, type AssistantAttachment, type AssistantBranch, type TurnOptions, type WebSource, type AssistantMessage, type AssistantSource, type Conversation, type ConversationDetail} from '../assistant'

const emit = defineEmits<{source: [AssistantSource]; back: []; logout: []}>()
const storageKey = 'farm-assistant-conversation:' + session.value?.user.id
const conversations = ref<Conversation[]>([])
const selected = ref('')
const messages = ref<AssistantMessage[]>([])
const draft = ref('')
const error = ref('')
const status = ref('')
const available = ref(false)
const loading = ref(false)
const generatingElsewhere = ref(false)
const moreConversations = ref(false)
const moreMessages = ref(false)
const showHistory = ref(false)
const collapseHistory = ref(false)
const narrowViewport = matchMedia('(max-width: 767px)')
const narrow = ref(narrowViewport.matches)
const historyToggle = ref<HTMLButtonElement>()
const drawerClose = ref<HTMLButtonElement>()
const transcript = ref<HTMLElement>()
const composer = ref<HTMLTextAreaElement>()
const settingsDialog = ref<HTMLDialogElement>()
const settingsSaving = ref(false)
const settingsTab = ref<'general' | 'model'>('general')
const settingsError = ref('')
const settingsNotice = ref('')
const working = ref(false)
const blocked = computed(() => !online.value || !reachable.value || !available.value)
const selectedTitle = computed(() => conversations.value.find(item => item.id === selected.value)?.title || '新会话')
const branches = ref<AssistantBranch[]>([])
const thinking = ref(false)
const search = ref(false)
const searchQuery = ref('')
const editMessage = ref<AssistantMessage>()
const editText = ref('')
const copied = ref('')
const menu = ref('')
const renameItem = ref<Conversation>()
const renameText = ref('')
const renameDialog = ref<HTMLDialogElement>()
const deleteItem = ref<Conversation>()
const deleteDialog = ref<HTMLDialogElement>()
const sourcesPanel = ref<WebSource[]>()
const sourceDialog = ref<HTMLDialogElement>()
const fileInput = ref<HTMLInputElement>()
const dragging = ref(false)
const followLatest = ref(true)
const theme=computed({get:()=>preferences.appearance,set:value=>{preferences.appearance=value}})
const dark=computed(()=>ledgerTheme.value==='dark')
const suggestions=computed(()=>{
  if(assistantFilters.value.length)return ['汇总当前范围的数据','按日期列出明细','有哪些需要核对的记录？']
  return session.value?.user.role==='ADMIN'?
    ['今天采摘了多少？','本月应发工资是多少？','哪些客户还有未收货款？','上个月哪块地的采摘人工成本最高？']:
    ['今天我录入了哪些采摘？','今天还有哪些工人未核对？','今天各产品的采摘数量是多少？']
})
type DraftFile = {key: string; file: File; state: 'uploading' | 'ready' | 'failed'; progress: number; error?: string; data?: AssistantAttachment; xhr?: XMLHttpRequest}
const draftFiles = ref<DraftFile[]>([])
const uploading = computed(() => draftFiles.value.some(f => f.state === 'uploading'))
const draftKey = computed(() => 'farm-assistant-draft:' + session.value?.user.id + ':' + (selected.value || 'new'))
let creating: Promise<void> | undefined
const historyGroups = computed(() => {
  const groups = new Map<string, Conversation[]>()
  const today = new Date(); today.setHours(0, 0, 0, 0)
  for (const item of conversations.value) {
    const date = new Date(item.updated_at || today)
    const days = Math.floor((today.getTime() - date.getTime()) / 86400000)
    const label = days < 1 ? '今天' : days < 7 ? '最近 7 天' : days < 30 ? '最近 30 天' : '更早'
    if (!groups.has(label)) groups.set(label, [])
    groups.get(label)!.push(item)
  }
  return groups
})
watch(draftKey, () => { draft.value = sessionStorage.getItem(draftKey.value) || ''; draftFiles.value = []; void resizeComposer() })
watch(draft, value => { sessionStorage.setItem(draftKey.value, value); void resizeComposer() })
async function resizeComposer() {
  await nextTick()
  if (composer.value) { composer.value.style.height = 'auto'; composer.value.style.height = Math.min(composer.value.scrollHeight, 336) + 'px' }
}
async function ensureConversation() {
  if (selected.value) return
  if (!creating) creating = (async () => {
    const item = await api<Conversation>('/assistant/conversations', {method: 'POST'})
    selected.value = item.id; conversations.value.unshift(item); remember(item.id)
  })().finally(() => { creating = undefined })
  await creating
}
function siblings(message: AssistantMessage) { return branches.value.filter(b => b.parentTurnId === (message.parentTurnId || '')) }
async function selectBranch(message: AssistantMessage, offset: number) {
  const choices = siblings(message); const index = choices.findIndex(b => b.turnId === message.turnId)
  const target = choices[index + offset]; if (!target || working.value || uploading.value) return
  try { await api(path() + '/branch', {method: 'PUT', body: JSON.stringify({turnId: target.turnId})}); await open(selected.value) }
  catch (cause) { fail(cause) }
}
function startEdit(message: AssistantMessage) { editMessage.value = message; editText.value = message.content }
function editEnter(event: KeyboardEvent) {
  if (narrow.value || event.shiftKey || event.ctrlKey || event.metaKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault(); void commitEdit()
}
async function commitEdit() {
  const old = editMessage.value; if (!old || !editText.value.trim()) return
  const text = editText.value; editMessage.value = undefined
  await send(old.parentTurnId || '', text, old.attachments || [], old.options)
}
async function regenerate(message: AssistantMessage) {
  const user = messages.value.find(m => m.turnId === message.turnId && m.speaker === 'user')
  if (user) await send(user.parentTurnId || '', user.content, user.attachments || [], user.options)
}
async function copyMessage(message: AssistantMessage) {
  try { await navigator.clipboard.writeText(message.content); copied.value = message.turnId + message.speaker; setTimeout(() => copied.value = '', 1800) }
  catch { error.value = '复制失败，请选择文字复制' }
}
function beginRename(item: Conversation) { menu.value = ''; renameItem.value = item; renameText.value = item.title; renameDialog.value?.showModal() }
async function rename() {
  if (!renameItem.value || !renameText.value.trim()) return
  try { await api(path(renameItem.value.id), {method: 'PATCH', body: JSON.stringify({title: renameText.value.trim()})}); renameDialog.value?.close(); await list() }
  catch (cause) { fail(cause) }
}
function askDelete(item: Conversation) { menu.value = ''; deleteItem.value = item; deleteDialog.value?.showModal() }
async function confirmDelete() { if (deleteItem.value) { await remove(deleteItem.value); deleteDialog.value?.close() } }
async function showSources(sources: WebSource[]) {
  sourcesPanel.value = sources; await nextTick()
  if (narrow.value) sourceDialog.value?.showModal(); else sourceDialog.value?.show()
}
async function downloadFile(file: AssistantAttachment) {
  try {
    const response = await apiResponse(path() + '/attachments/' + file.id)
    const url = URL.createObjectURL(await response.blob()); const link = document.createElement('a'); link.href = url; link.download = file.name; link.click(); setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (cause) { fail(cause) }
}
async function addFiles(files: File[]) {
  if (working.value || blocked.value) return
  const invalid = attachmentError(files, draftFiles.value.length)
  if (invalid) { error.value = invalid; return }
  const previousDraft = draft.value
  try { await ensureConversation(); draft.value = previousDraft }
  catch (cause) { fail(cause); return }
  const items = files.map(file => ({key: crypto.randomUUID(), file, state: 'uploading' as const, progress: 0}))
  draftFiles.value.push(...items)
  // Keep provider parsing concurrency within its documented upload limits.
  for (const item of items) { const row = draftFiles.value.find(f => f.key === item.key); if (row) await uploadFile(row) }
}
function uploadFile(item: DraftFile): Promise<void> {
  const conversation = selected.value
  item.state = 'uploading'; item.error = ''; item.progress = 0
  return new Promise(resolve => {
    const xhr = new XMLHttpRequest(); item.xhr = xhr
    xhr.open('POST', '/api' + path(conversation) + '/attachments')
    xhr.setRequestHeader('Authorization', 'Bearer ' + session.value?.token); xhr.timeout = 300000
    xhr.upload.onprogress = e => { if (e.lengthComputable) item.progress = Math.round(e.loaded / e.total * 90) }
    const failed = (message: string) => { item.state = 'failed'; item.error = message; resolve() }
    xhr.onerror = () => failed('上传连接失败，请重试'); xhr.ontimeout = () => failed('解析超时，请重试'); xhr.onabort = () => failed('上传已取消')
    xhr.onload = () => {
      let data: AssistantAttachment & {message?: string}
      try { data = JSON.parse(xhr.responseText) } catch { failed('上传响应无效，请重试'); return }
      if (xhr.status < 200 || xhr.status >= 300) { failed(data.message || '上传失败，请重试'); return }
      if (disposed || !draftFiles.value.some(f => f.key === item.key)) { void apiResponse(path(conversation) + '/attachments/' + data.id, {method: 'DELETE'}).catch(() => {}); resolve(); return }
      item.data = data; item.progress = 100; item.state = 'ready'; resolve()
    }
    const form = new FormData(); form.append('file', item.file); xhr.send(form)
  })
}
async function removeDraftFile(item: DraftFile) {
  item.xhr?.abort()
  if (item.data) {
    try { await apiResponse(path() + '/attachments/' + item.data.id, {method: 'DELETE'}) }
    catch (cause) { fail(cause); return }
  }
  draftFiles.value = draftFiles.value.filter(f => f.key !== item.key)
}
function pasteFiles(event: ClipboardEvent) {
  const files = Array.from(event.clipboardData?.files || []); if (files.length) { event.preventDefault(); void addFiles(files) }
}
function dropFiles(event: DragEvent) { dragging.value = false; void addFiles(Array.from(event.dataTransfer?.files || [])) }
let listPage = 1
let generation: {controller: AbortController; turnId: string; conversationId: string} | undefined
let poll: ReturnType<typeof setTimeout> | undefined
let follow = true
let disposed = false

function path(id = selected.value) { return '/assistant/conversations/' + encodeURIComponent(id) }
function remember(id: string) {
  if (id) sessionStorage.setItem(storageKey, id)
  else sessionStorage.removeItem(storageKey)
}
function fail(cause: unknown) { error.value = cause instanceof Error ? cause.message : '经营助手暂不可用' }
function openSettings() {
  settingsTab.value = session.value?.user.role === 'ADMIN' && !available.value ? 'model' : 'general'
  settingsError.value = ''
  settingsDialog.value?.showModal()
}
function clearSettingsInput() {
  settingsDialog.value?.querySelector('form')?.reset()
}
async function saveSettings(event: Event) {
  const form = event.currentTarget as HTMLFormElement
  const apiKey = String(new FormData(form).get('apiKey') ?? '').trim()
  if (!apiKey || settingsSaving.value) return
  settingsSaving.value = true
  settingsError.value = ''
  try {
    const state = await api<{available: boolean}>('/assistant/settings', {
      method: 'PUT', body: JSON.stringify({apiKey}),
    })
    available.value = state.available
    settingsNotice.value = 'DeepSeek API Key 已保存'
    settingsDialog.value?.close()
  } catch (cause) {
    settingsError.value = cause instanceof Error ? cause.message : '保存失败'
  } finally {
    settingsSaving.value = false
  }
}
function trackScroll() {
  if (!transcript.value) return
  const {scrollHeight, scrollTop, clientHeight} = transcript.value
  follow = scrollHeight - scrollTop - clientHeight < 80
  followLatest.value = follow
}
async function toggleHistory() {
  if (!narrow.value) {
    collapseHistory.value = !collapseHistory.value
    return
  }
  showHistory.value = true
  await nextTick()
  drawerClose.value?.focus()
}
async function closeHistory() {
  if (!showHistory.value) return
  showHistory.value = false
  await nextTick()
  historyToggle.value?.focus()
}
function resizeHistory(event: MediaQueryListEvent) {
  narrow.value = event.matches
  if (!event.matches) void closeHistory()
}
async function scrollLatest(force = false) {
  await nextTick()
  if ((force || follow) && transcript.value) transcript.value.scrollTop = transcript.value.scrollHeight
}
async function list(reset = true) {
  const page = reset ? 1 : listPage + 1
  const rows = await api<Conversation[]>('/assistant/conversations?page=' + page)
  conversations.value = reset ? rows : [...conversations.value, ...rows.filter(row => !conversations.value.some(old => old.id === row.id))]
  listPage = page
  moreConversations.value = rows.length === 40
}
async function open(id: string, silent = false) {
  clearTimeout(poll)
  if (!silent) { loading.value = true; error.value = '' }
  try {
    const detail = await api<ConversationDetail>(path(id))
    if (disposed || silent && selected.value !== id) return
    selected.value = id
    remember(id)
    messages.value = detail.messages
    branches.value = detail.branches || []
    moreMessages.value = detail.messages[0]?.parentTurnId !== undefined ? Boolean(detail.messages[0].parentTurnId) : (detail.messages[0]?.number ?? 1) > 1
    generatingElsewhere.value = detail.generating
    if (!conversations.value.some(item => item.id === id)) conversations.value.unshift(detail.conversation)
    if (!silent) { void closeHistory(); follow = true }
    void scrollLatest(!silent)
    if (detail.generating && !generation) poll = setTimeout(() => void open(id, true), 1800)
  } catch (cause) {
    if (!silent) fail(cause)
  } finally {
    if (!silent) loading.value = false
  }
}
async function initialize() {
  if (!online.value || loading.value || working.value) return
  loading.value = true
  error.value = ''
  try {
    const settings = await api<{available: boolean}>('/assistant/status')
    available.value = settings.available
    await list()
    const saved = sessionStorage.getItem(storageKey)
    const initial = selected.value || (!assistantFilters.value.length && (saved || conversations.value[0]?.id))
    if (initial) await open(initial)
  } catch (cause) { fail(cause) }
  finally { loading.value = false }
}
async function fresh() {
  if (working.value || loading.value || uploading.value) return
  clearTimeout(poll)
  selected.value = ''
  generatingElsewhere.value = false
  moreMessages.value = false
  showHistory.value = false
  messages.value = []
  error.value = ''
  status.value = ''
  draft.value = sessionStorage.getItem(draftKey.value) || ''
  branches.value = []; editMessage.value = undefined
  remember('')
  await nextTick()
  composer.value?.focus()
}
async function earlier() {
  const before = messages.value[0]?.number
  if (!before || working.value || loading.value) return
  loading.value = true
  const oldHeight = transcript.value?.scrollHeight ?? 0
  try {
    const page = await api<ConversationDetail>(path() + '?before=' + before)
    moreMessages.value = page.messages[0]?.parentTurnId !== undefined ? Boolean(page.messages[0].parentTurnId) : (page.messages[0]?.number ?? 1) > 1
    messages.value = [...page.messages, ...messages.value]
    await nextTick()
    if (transcript.value) transcript.value.scrollTop += transcript.value.scrollHeight - oldHeight
  } catch (cause) { fail(cause) }
  finally { loading.value = false }
}
async function remove(item: Conversation) {
  if (loading.value || working.value || uploading.value) return
  try {
    await apiResponse(path(item.id), {method: 'DELETE'})
    if (selected.value === item.id) await fresh()
    await list()
  } catch (cause) { fail(cause) }
}
async function more() {
  try { await list(false) }
  catch (cause) { fail(cause) }
}
function turnId() {
  if (crypto.randomUUID) return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6]! & 15) | 64
  bytes[8] = (bytes[8]! & 63) | 128
  const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('')
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join('-')
}
async function send(parentTurnId?: string, replacement?: string, oldFiles?: AssistantAttachment[], oldOptions?: AssistantMessage['options']) {
  const raw=(replacement??draft.value).trim()
  const withScope=replacement===undefined&&assistantFilters.value.length>0
  const text=withScope?'查询范围（仅作筛选条件） '+JSON.stringify(assistantFilters.value)+'\n'+raw:raw
  if(!raw)return
  if(text.length>4000){error.value='问题与查询条件合计超过 4000 字，请缩短后再发送';return}
  if (!text || working.value || loading.value || generatingElsewhere.value || blocked.value || uploading.value) return
  if (!oldFiles && draftFiles.value.some(f => f.state !== 'ready')) { error.value = '请重试或移除上传失败的附件'; return }
  const options: TurnOptions = {parentTurnId, attachmentIds: (oldFiles || draftFiles.value.flatMap(f => f.data ? [f.data] : [])).map(f => f.id),
    thinking: oldOptions?.thinking ?? thinking.value, search: oldOptions?.search ?? search.value, searchQuery: oldOptions?.searchQuery ?? searchQuery.value.trim()}
  if (options.search && !options.searchQuery) { error.value = '请填写公开搜索关键词'; return }
  working.value = true
  error.value = ''
  status.value = '正在连接 DeepSeek'
  const pair = turnId()
  const number = (messages.value.at(-1)?.number ?? 0) + 1
  try {
    await ensureConversation()
    if (disposed) return
    const files = oldFiles || draftFiles.value.flatMap(f => f.data ? [f.data] : [])
    if (parentTurnId !== undefined) {
      const index = messages.value.findLastIndex(m => m.turnId === parentTurnId)
      messages.value = index < 0 ? [] : messages.value.slice(0, index + 1)
    }
    if(withScope)assistantFilters.value=[]
    draft.value = ''
    const controller = new AbortController()
    generation = {controller, turnId: pair, conversationId: selected.value}
    const parent = parentTurnId ?? messages.value.at(-1)?.turnId ?? ''
    messages.value.push({turnId: pair, number, speaker: 'user', content: text, status: 'DONE', sources: [], parentTurnId: parent, attachments: files, options},
      {turnId: pair, number, speaker: 'assistant', content: '', status: 'INTERRUPTED', sources: [], parentTurnId: parent, thinking: '', webSources: []})
    follow = true
    void scrollLatest(true)
    const answer = messages.value[messages.value.length - 1]!
    let finished = false
    for await (const event of assistantEvents(path() + '/turns', pair, text, controller.signal, options)) {
      if (disposed) return
      if (event.type === 'delta') { answer.content += event.text; status.value = ''; void scrollLatest() }
      if (event.type === 'thinking') { answer.thinking = (answer.thinking || '') + event.text; status.value = '正在深度思考'; void scrollLatest() }
      if (event.type === 'webSources') answer.webSources = event.sources
      if (event.type === 'reset') answer.content = ''
      if (event.type === 'status') status.value = event.message
      if (event.type === 'error') throw new Error(event.message)
      if (event.type === 'done') {
        Object.assign(answer, {content: event.content, status: event.status, sources: event.sources, thinking: event.thinking || answer.thinking, webSources: event.webSources || answer.webSources})
        draftFiles.value = []
        finished = true
        void scrollLatest()
      }
    }
    if (!finished && !controller.signal.aborted) throw new Error('连接中断，已提交的消息保留在会话中')
    const detail = await api<ConversationDetail>(path())
    branches.value = detail.branches || []
    await nextTick(); if (transcript.value) void renderAssistantCharts(transcript.value)
    if (!narrow.value) composer.value?.focus(); else composer.value?.blur()
  } catch (cause) {
    if (!disposed) {
      fail(cause)
      if (selected.value) {
        const detail = await api<ConversationDetail>(path()).catch(() => null)
        if (detail && !detail.generating) {
          messages.value = detail.messages
          branches.value = detail.branches || []
          if (messages.value.some(item => item.turnId === pair)) draftFiles.value = []
          if (!messages.value.some(item => item.turnId === pair)) draft.value = text
        }
      }
    }
  } finally {
    generation = undefined
    status.value = ''
    working.value = false
    if (selected.value && !disposed) void list().catch(() => {})
  }
}
function enter(event: KeyboardEvent) {
  if (event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  void send()
}
async function stop() {
  const current = generation
  if (!current) return
  try {
    await apiResponse(path(current.conversationId) + '/turns/' + current.turnId + '/stop', {method: 'POST'})
  } catch (cause) { fail(cause) }
}
function showStatus(message: AssistantMessage) {
  if (message.status === 'STOPPED') return '已停止生成'
  if (message.status === 'FAILED') return '回复生成失败'
  if (message.status === 'INTERRUPTED') return '回复未完成'
  return ''
}
onMounted(() => {
  narrowViewport.addEventListener('change', resizeHistory)
  draft.value = sessionStorage.getItem(draftKey.value) || ''
  void initialize()
})
watch(online, value => { if (value) void initialize() })
onBeforeUnmount(() => {
  disposed = true
  narrowViewport.removeEventListener('change', resizeHistory)
  draftFiles.value.forEach(f => f.xhr?.abort())
  clearTimeout(poll)
  generation?.controller.abort()
})
watch(messages, async () => { if (!working.value) { await nextTick(); if (transcript.value) void renderAssistantCharts(transcript.value) } })
</script>

<template>
  <main class="assistant" :class="{'history-collapsed':collapseHistory, dark}" @keydown.esc="closeHistory" @dragover.prevent="dragging = true" @dragleave.self="dragging = false" @drop.prevent="dropFiles">
    <div v-if="dragging" class="drop-mask" @dragleave="dragging = false"><Paperclip :size="40"/><strong>将文件拖到这里</strong><span>支持图片、PDF、Excel、CSV 和 Word</span></div>
    <button v-if="showHistory" class="history-backdrop" aria-label="关闭会话历史" tabindex="-1" @click="closeHistory"></button>
    <aside id="assistant-history" class="assistant-history" :class="{expanded:showHistory}" aria-label="会话历史">
      <div class="history-heading"><span>经营助手</span><button ref="drawerClose" class="icon-button drawer-close" aria-label="收起会话历史" @click="closeHistory"><X :size="20"/></button><button class="icon-button desktop-collapse" aria-label="收起侧栏" @click="toggleHistory"><PanelLeft :size="20"/></button></div>
      <button class="new-conversation" :disabled="working || loading || uploading" @click="fresh"><Plus :size="19"/>新会话</button>
      <div class="history-list">
        <p v-if="!conversations.length && !loading" class="muted">暂无会话</p>
        <section v-for="[label, items] in historyGroups" :key="label" class="history-group"><h2>{{ label }}</h2>
          <div v-for="item in items" :key="item.id" class="history-row" :class="{active:selected === item.id}">
            <button class="history-item" :aria-current="selected === item.id ? 'true' : undefined" :disabled="working || loading || uploading" :title="item.title" @click="open(item.id)">{{ item.title }}</button>
            <button class="icon-button history-menu-toggle" :aria-label="'会话操作 ' + item.title" :aria-expanded="menu === item.id" :disabled="working || loading || uploading" @click="menu = menu === item.id ? '' : item.id"><Ellipsis :size="19"/></button>
            <div v-if="menu === item.id" class="history-menu"><button @click="beginRename(item)"><Pencil :size="15"/>重命名</button><button class="delete-action" :aria-label="'删除会话 ' + item.title" @click="askDelete(item)"><Trash2 :size="15"/>删除</button></div>
          </div>
        </section>
        <button v-if="moreConversations" :disabled="loading" @click="more">更多会话</button>
      </div>
      <button class="sidebar-settings" :aria-label="session?.user.role === 'ADMIN' ? '侧栏设置' : '外观设置'" @click="openSettings"><Settings :size="20"/>设置</button>
    </aside>
    <div class="assistant-workspace" :class="{'with-sources':sourcesPanel?.length}" :inert="showHistory">
      <header class="assistant-heading">
        <div class="button-row"><button ref="historyToggle" class="icon-button" aria-label="会话历史" aria-controls="assistant-history" :aria-expanded="narrow ? showHistory : !collapseHistory" @click="toggleHistory"><PanelLeft :size="20"/></button><h1>经营助手</h1><button class="icon-button mobile-new" aria-label="新会话" :disabled="working || loading || uploading" @click="fresh"><Plus :size="22"/></button></div>
        <div class="button-row"><button class="back-button" @click="emit('back')"><ArrowLeft :size="16"/>返回账本</button><button v-if="session?.user.role === 'ADMIN'" class="icon-button" aria-label="设置" title="设置" @click="openSettings"><Settings :size="20"/></button><button class="icon-button" aria-label="退出登录" title="退出登录" @click="emit('logout')"><LogOut :size="18"/></button></div>
      </header>
      <p v-if="!online || !reachable" class="notice" role="status">经营助手需要联网。</p>
      <p v-else-if="!available && !loading" class="notice" role="status">{{ session?.user.role === 'ADMIN' ? '请在设置中配置 DeepSeek API Key。' : '经营助手暂不可用，请联系老板配置 DeepSeek。' }} <button v-if="session?.user.role==='ADMIN'" @click="openSettings">去配置</button><button @click="initialize">重新检查</button></p>
      <p v-if="error" class="notice danger" role="alert">{{ error }}<button class="icon-button" aria-label="关闭提示" @click="error = ''"><X :size="14"/></button></p>
      <p v-if="settingsNotice" class="notice" role="status">{{ settingsNotice }}</p>
      <div class="assistant-chat" :class="{'empty-chat':!messages.length && !status && !generatingElsewhere}">
        <div v-if="!messages.length" class="welcome"><h2 class="assistant-welcome">{{ selectedTitle === '新会话' ? '今天有什么可以帮到你？' : selectedTitle }}</h2></div>
        <div v-show="messages.length || status || generatingElsewhere" ref="transcript" class="assistant-transcript" aria-label="聊天消息" @scroll.passive="trackScroll">
          <div class="transcript-content"><button v-if="moreMessages" class="earlier" :disabled="loading || working" @click="earlier">查看更早消息</button>
            <article v-for="(message,index) in messages" :key="message.turnId + message.speaker" class="assistant-message" :class="message.speaker === 'user' ? 'user' : 'bot'" :aria-label="message.speaker === 'user' ? '你的问题' : '助手回复'">
              <div v-if="message.speaker === 'user' && message.attachments?.length" class="message-files"><button v-for="file in message.attachments" :key="file.id" class="file-card" @click="downloadFile(file)"><FileText :size="24"/><span>{{ file.name }}<small>{{ (file.byte_size / 1024).toFixed(1) }} KB</small></span></button></div>
              <div v-if="editMessage?.turnId === message.turnId && message.speaker === 'user'" class="message-editor"><textarea v-model="editText" aria-label="修改问题" maxlength="4000" @keydown.esc="editMessage = undefined" @keydown.enter="editEnter"/><div><button @click="editMessage = undefined">取消</button><button class="primary" :disabled="!editText.trim() || working" @click="commitEdit">发送</button></div></div>
              <p v-else-if="message.speaker === 'user'" class="user-text">{{ message.content }}</p>
              <template v-else><details v-if="message.thinking" class="thinking-block"><summary>{{ working && index === messages.length - 1 ? '正在深度思考' : '已深度思考' }}</summary><p>{{ message.thinking }}</p></details><div v-if="message.content" class="formatted-answer" v-html="renderAssistantMarkdown(message.content)"></div><span v-else-if="working && index === messages.length - 1" class="waiting-dots" aria-label="正在等待回复"><i/><i/><i/></span></template>
              <p v-if="message.speaker === 'assistant' && (!(working || generatingElsewhere) || index !== messages.length - 1) && showStatus(message)" class="muted">{{ showStatus(message) }}</p>
              <div v-if="message.sources.length" class="assistant-sources" aria-label="回答依据"><strong class="internal-label">账本依据</strong><button v-for="(source,sourceIndex) in message.sources" :key="sourceIndex" class="source" @click="emit('source',source)"><strong>{{ source.label }} {{ sourcePeriod(source) }}</strong><small>{{ source.scope }}{{ source.search ? ' · ' + source.search : '' }}</small></button></div>
              <button v-if="message.webSources?.length" class="source-pill" @click="showSources(message.webSources)"><Globe :size="16"/>{{ message.webSources.length }} 个公开来源<ChevronRight :size="14"/></button>
              <div v-if="!working && !generatingElsewhere && editMessage?.turnId !== message.turnId" class="message-actions">
                <template v-if="siblings(message).length > 1"><button class="icon-button" aria-label="上一个分支" :disabled="siblings(message)[0]?.turnId === message.turnId" @click="selectBranch(message,-1)"><ChevronLeft :size="16"/></button><span>{{ siblings(message).findIndex(b => b.turnId === message.turnId) + 1 }}/{{ siblings(message).length }}</span><button class="icon-button" aria-label="下一个分支" :disabled="siblings(message).at(-1)?.turnId === message.turnId" @click="selectBranch(message,1)"><ChevronRight :size="16"/></button></template>
                <button class="icon-button" :aria-label="message.speaker === 'user' ? '复制问题' : '复制回答'" @click="copyMessage(message)"><Check v-if="copied === message.turnId + message.speaker" :size="16"/><Copy v-else :size="16"/></button>
                <button v-if="message.speaker === 'user'" class="icon-button" aria-label="编辑问题" @click="startEdit(message)"><Pencil :size="16"/></button><button v-else class="icon-button" aria-label="重新生成" @click="regenerate(message)"><RotateCw :size="17"/></button>
              </div>
            </article>
            <p v-if="status || generatingElsewhere" class="muted generation-status" role="status">{{ status || '会话正在生成回复' }}</p>
          </div>
        </div>
        <button v-if="messages.length && !followLatest" class="jump-latest icon-button" aria-label="回到最新消息" @click="scrollLatest(true)"><ArrowDown :size="18"/></button>
        <div class="composer-container"><form class="assistant-composer" @submit.prevent="send()">
          <div v-if="assistantFilters.length" class="query-context">
            <small>随问题发送的查询条件</small>
            <button type="button" v-for="(tag,index) in assistantFilters" :key="index" :aria-label="'移除条件 '+tag" :disabled="working" @click="assistantFilters.splice(index,1)">{{tag}}<X :size="14"/></button>
          </div>
          <div v-if="draftFiles.length" class="draft-files"><div v-for="file in draftFiles" :key="file.key" class="file-card" :class="{failed:file.state === 'failed'}"><FileText :size="24"/><span>{{ file.file.name }}<small>{{ file.state === 'ready' ? '已上传' : file.state === 'failed' ? file.error : file.progress < 90 ? '上传中 ' + file.progress + '%' : '正在解析…' }}</small></span><button v-if="file.state === 'failed'" type="button" class="icon-button" :aria-label="'重试上传 ' + file.file.name" @click="uploadFile(file)"><RotateCw :size="15"/></button><button type="button" class="icon-button" :aria-label="'移除附件 ' + file.file.name" @click="removeDraftFile(file)"><X :size="15"/></button></div></div>
          <textarea ref="composer" v-model="draft" aria-label="向经营助手提问" rows="1" maxlength="4000" placeholder="输入消息" :disabled="blocked || loading" @keydown.enter="enter" @paste="pasteFiles"></textarea>
          <div v-if="search" class="search-query"><label><Globe :size="14"/><input v-model="searchQuery" aria-label="公开搜索关键词" maxlength="128" placeholder="填写公开搜索关键词，不含内部明细" :disabled="working"/></label></div>
          <div class="composer-actions"><div class="composer-tools"><button type="button" class="tool-toggle" :aria-pressed="thinking" :disabled="working" @click="thinking = !thinking"><Brain :size="16"/><span>深度思考</span></button><button type="button" class="tool-toggle" :aria-pressed="search" :disabled="working" @click="search = !search"><Globe :size="16"/><span>联网搜索</span></button></div><div class="send-tools"><input ref="fileInput" class="file-input" type="file" :accept="attachmentAccept" multiple aria-label="选择附件" @change="addFiles(Array.from(($event.target as HTMLInputElement).files || [])); ($event.target as HTMLInputElement).value = ''"/><button type="button" class="icon-button" aria-label="上传附件" :disabled="blocked || working" @click="fileInput?.click()"><Paperclip :size="21"/></button><button v-if="working" type="button" class="send-button" aria-label="停止生成" :disabled="!generation" @click="stop"><Square :size="15"/></button><button v-else type="submit" class="send-button" aria-label="发送" :disabled="blocked || generatingElsewhere || loading || uploading || !draft.trim()"><ArrowUp :size="20"/></button></div></div>
        </form><p class="content-hint">内容由 AI 生成，请核对重要信息</p></div>
        <div v-if="!messages.length && !working" class="prompt-suggestions"><button v-for="item in suggestions" :key="item" :disabled="blocked || loading" @click="draft=item;composer?.focus()">{{item}}</button></div>
      </div>
    </div>
    <dialog ref="settingsDialog" class="assistant-dialog assistant-settings" aria-labelledby="assistant-settings-title" @cancel="settingsSaving && $event.preventDefault()" @close="clearSettingsInput">
      <div class="dialog-heading"><h2 id="assistant-settings-title">经营助手设置</h2><button type="button" class="icon-button" aria-label="关闭设置" @click="settingsDialog?.close()"><X :size="20"/></button></div>
      <div class="settings-layout"><nav aria-label="设置分类"><button :aria-current="settingsTab === 'general' ? 'page' : undefined" @click="settingsTab = 'general'"><Settings :size="18"/>通用设置</button><button v-if="session?.user.role === 'ADMIN'" :aria-current="settingsTab === 'model' ? 'page' : undefined" @click="settingsTab = 'model'"><Brain :size="18"/>模型配置</button></nav>
        <div v-show="settingsTab === 'general'" class="settings-content"><label class="theme-label"><Palette :size="19"/>外观<select v-model="theme" aria-label="外观"><option value="system">跟随系统</option><option value="light">浅色</option><option value="dark">深色</option></select></label><div class="setting-row"><span>语言</span><span class="muted">简体中文</span></div></div>
        <form v-if="session?.user.role === 'ADMIN'" v-show="settingsTab === 'model'" class="settings-content" autocomplete="off" @submit.prevent="saveSettings"><p class="muted">{{ available ? '已配置 DeepSeek API Key，可在这里更换。' : '输入 API Key 开始使用' }}</p><label>DeepSeek API Key<input name="apiKey" type="password" autocomplete="off" spellcheck="false" maxlength="512" required placeholder="请输入 API Key"/></label><p v-if="settingsError" class="notice danger" role="alert">{{ settingsError }}</p><div class="button-row settings-actions"><button type="button" :disabled="settingsSaving" @click="settingsDialog?.close()">取消</button><button type="submit" class="primary" :disabled="settingsSaving">{{ settingsSaving ? '保存中…' : '保存' }}</button></div></form>
      </div>
    </dialog>
    <dialog ref="renameDialog" class="assistant-dialog" aria-label="重命名会话"><form @submit.prevent="rename"><h2>重命名会话</h2><input v-model="renameText" aria-label="会话名称" maxlength="120" required autofocus/><div class="dialog-actions"><button type="button" @click="renameDialog?.close()">取消</button><button class="primary" :disabled="!renameText.trim()">保存</button></div></form></dialog>
    <dialog ref="deleteDialog" class="assistant-dialog" aria-label="删除会话"><h2>删除会话</h2><p>确定删除「{{ deleteItem?.title }}」？其中的消息、分支和附件将一并删除。</p><div class="dialog-actions"><button @click="deleteDialog?.close()">取消</button><button class="destructive" @click="confirmDelete">删除</button></div></dialog>
    <dialog ref="sourceDialog" class="assistant-dialog source-dialog" aria-label="公开搜索来源" @close="sourcesPanel = undefined" @keydown.esc="sourceDialog?.close()"><div class="dialog-heading"><h2>公开搜索来源</h2><button class="icon-button" aria-label="关闭来源" @click="sourceDialog?.close()"><X :size="20"/></button></div><article v-for="(source,index) in sourcesPanel" :key="index"><a v-if="safeWebUrl(source.url)" :href="source.url" target="_blank" rel="noopener noreferrer">{{ index + 1 }}. {{ source.title }}</a><p>{{ source.snippet }}</p></article></dialog>
  </main>
</template>

<style scoped src="./assistant-workspace.css"></style>
<style scoped>
.query-context{display:flex;gap:6px;flex-wrap:wrap;padding:6px 8px;max-height:22vh;overflow:auto;align-items:center}
.query-context small,.internal-label{color:var(--chat-muted);font-size:var(--aux)}
.assistant .query-context button{border:1px solid var(--chat-line);border-radius:8px;padding:5px 9px;font-size:var(--aux);overflow-wrap:anywhere;text-align:left;color:inherit}
.assistant .prompt-suggestions button{font-size:var(--aux);min-height:38px;border-radius:12px}
.assistant .assistant-sources{align-items:center}
.assistant .assistant-sources .source strong{font-weight:650}
.assistant :deep(.markdown-body strong){font-variant-numeric:tabular-nums}
@media(max-width:600px){.assistant .prompt-suggestions button{min-height:44px;max-width:100%;white-space:normal}.empty-chat{overflow-y:auto}}
</style>
