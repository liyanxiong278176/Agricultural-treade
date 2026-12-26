import { computed, reactive, watch } from 'vue'
import {session} from './data'

export type Appearance = 'light' | 'dark' | 'system'
interface Preferences {
  appearance: Appearance
  large: boolean
  compact: boolean
  collapsed: boolean
  field: boolean
}
const defaults: Preferences = {appearance:'light',large:false,compact:false,collapsed:false,field:false}
const media=window.matchMedia('(prefers-color-scheme: dark)')
const system=reactive({dark:media.matches})
media.addEventListener('change',e=>{system.dark=e.matches})
export const preferences=reactive<Preferences>({...defaults})
export const ledgerTheme=computed(()=>preferences.appearance==='system'?(system.dark?'dark':'light'):preferences.appearance)
export function resetPreferences(){Object.assign(preferences,defaults)}
function storageKey(id:string){return 'farm-ledger-preferences:'+id}
watch(()=>session.value?.user.id,id=>{
  resetPreferences()
  if(!id)return
  try{
    const saved=JSON.parse(localStorage.getItem(storageKey(id))||'null')
    if(!saved){
      if(localStorage.getItem('farm-ledger-theme')==='dark')preferences.appearance='dark'
      return
    }
    if(['light','dark','system'].includes(saved.appearance))preferences.appearance=saved.appearance
    for(const k of ['large','compact','collapsed','field'] as const)preferences[k]=saved[k]===true
  }catch{/* Storage is optional on shared devices. */}
},{immediate:true,flush:'sync'})
watch([ledgerTheme,preferences],()=>{
  const root=document.documentElement.dataset
  root.ledgerTheme=ledgerTheme.value
  root.fontSize=preferences.large?'large':'standard'
  root.density=preferences.compact?'compact':'standard'
  root.fieldMode=String(preferences.field)
  const id=session.value?.user.id
  if(id)try{localStorage.setItem(storageKey(id),JSON.stringify(preferences))}catch{/* Use current-tab preferences. */}
},{immediate:true})
export function toggleLedgerTheme(){preferences.appearance=ledgerTheme.value==='dark'?'light':'dark'}
