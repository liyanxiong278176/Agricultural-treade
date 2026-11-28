import MarkdownIt from 'markdown-it'
import hljs from 'highlight.js/lib/common'
import katex from 'katex'
import DOMPurify from 'dompurify'
import 'highlight.js/styles/github.css'
import 'katex/dist/katex.min.css'

const md = new MarkdownIt({html: false, linkify: true, breaks: true, highlight(code, lang) {
  return lang && hljs.getLanguage(lang) ? hljs.highlight(code, {language: lang, ignoreIllegals: true}).value : ''
}})
const fence = md.renderer.rules.fence!
md.disable('image')
md.renderer.rules.link_open = (tokens, index, options, env, self) => {
  tokens[index]!.attrSet('target', '_blank'); tokens[index]!.attrSet('rel', 'noopener noreferrer')
  return self.renderToken(tokens, index, options)
}
md.renderer.rules.fence = (tokens, index, options, env, self) => {
  const token = tokens[index]!
  if (token.info.trim() === 'mermaid') return `<pre class="mermaid-source">${md.utils.escapeHtml(token.content)}</pre>`
  return fence(tokens, index, options, env, self)
}
md.inline.ruler.before('escape', 'math', (state, silent) => {
  if (state.src[state.pos] !== '$' || state.src[state.pos + 1] === '$') return false
  const end = state.src.indexOf('$', state.pos + 1)
  if (end <= state.pos + 1) return false
  if (!silent) {
    const token = state.push('math_inline', '', 0)
    token.content = state.src.slice(state.pos + 1, end)
  }
  state.pos = end + 1
  return true
})
md.renderer.rules.math_inline = (tokens, index) => katex.renderToString(tokens[index]!.content, {throwOnError: false, trust: false, strict: 'ignore'})
md.block.ruler.before('fence', 'math_block', (state, start, end, silent) => {
  const offset = state.bMarks[start]! + state.tShift[start]!
  if (!state.src.slice(offset, state.eMarks[start]).trim().startsWith('$$')) return false
  let next = start
  let text = state.src.slice(offset + 2, state.eMarks[start]).trim()
  if (text.endsWith('$$')) text = text.slice(0, -2)
  else {
    for (next = start + 1; next < end; next++) {
      const line = state.src.slice(state.bMarks[next]! + state.tShift[next]!, state.eMarks[next]).trim()
      if (line.endsWith('$$')) { text += '\n' + line.slice(0, -2); break }
      text += '\n' + line
    }
    if (next >= end) return false
  }
  if (silent) return true
  const token = state.push('math_block', '', 0); token.content = text; token.block = true
  state.line = next + 1
  return true
})
md.renderer.rules.math_block = (tokens, index) => katex.renderToString(tokens[index]!.content, {displayMode: true, throwOnError: false, trust: false})
export function renderAssistantMarkdown(text: string) {
  return DOMPurify.sanitize('<div class="assistant-rich-text">' + md.render(text) + '</div>', {USE_PROFILES: {html: true, mathMl: true}, ADD_ATTR: ['target']})
}
let chartId = 0
export async function renderAssistantCharts(root: HTMLElement) {
  const nodes = Array.from(root.querySelectorAll<HTMLElement>('pre.mermaid-source:not([data-rendered])'))
  if (!nodes.length) return
  const {default: mermaid} = await import('mermaid')
  mermaid.initialize({startOnLoad: false, securityLevel: 'strict', suppressErrorRendering: true, maxTextSize: 30000})
  for (const node of nodes) {
    const source = node.textContent ?? ''; node.dataset.rendered = 'true'
    try {
      const {svg} = await mermaid.render('assistant-chart-' + ++chartId, source)
      if (!node.isConnected) continue
      node.innerHTML = DOMPurify.sanitize(svg, {USE_PROFILES: {svg: true, svgFilters: true}})
    } catch { node.textContent = source; node.setAttribute('aria-label', '图表尚未完成或格式无效，显示原文') }
  }
}
