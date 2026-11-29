import {ref} from 'vue'

type LedgerTheme = 'light' | 'dark'
const storageKey = 'farm-ledger-theme'

function savedTheme(): LedgerTheme {
  try { return localStorage.getItem(storageKey) === 'dark' ? 'dark' : 'light' }
  catch { return 'light' }
}

export const ledgerTheme = ref<LedgerTheme>(savedTheme())
document.documentElement.dataset.ledgerTheme = ledgerTheme.value

export function toggleLedgerTheme() {
  ledgerTheme.value = ledgerTheme.value === 'dark' ? 'light' : 'dark'
  document.documentElement.dataset.ledgerTheme = ledgerTheme.value
  try { localStorage.setItem(storageKey, ledgerTheme.value) } catch { /* Still switch when storage is unavailable. */ }
}
