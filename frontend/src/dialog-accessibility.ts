/** Applies keyboard and inert behavior to existing and asynchronously mounted dialogs. */
export function installDialogAccessibility(){
  const states=new Map<HTMLElement,HTMLElement|null>()
  const inerted=new Map<HTMLElement,boolean>()
  let active:HTMLElement|undefined
  const focusable=(root:HTMLElement)=>Array.from(root.querySelectorAll<HTMLElement>('button,input,select,textarea,a[href],summary,[tabindex]')).filter(el=>!el.hasAttribute('disabled')&&el.tabIndex>=0&&!!el.getClientRects().length&&!el.closest('[inert]'))
  function restoreBackground(){for(const [el,value]of inerted)el.inert=value;inerted.clear()}
  function sync(){
    const dialogs=Array.from(document.querySelectorAll<HTMLElement>('[role="dialog"][aria-modal="true"],[role="alertdialog"][aria-modal="true"]'))
    const next=dialogs.at(-1)
    if(next===active)return
    restoreBackground();active=next;document.body.classList.toggle('dialog-open',!!next)
    for(const [el,trigger]of states)if(!dialogs.includes(el)){states.delete(el);if(trigger?.isConnected)trigger.focus({preventScroll:true})}
    if(!next)return
    if(!states.has(next))states.set(next,document.activeElement instanceof HTMLElement?document.activeElement:null)
    let branch:HTMLElement=next.closest<HTMLElement>('.modal-shade')||next
    while(branch.parentElement){for(const sibling of branch.parentElement.children)if(sibling!==branch&&sibling instanceof HTMLElement&&!sibling.classList.contains('menu-backdrop')&&!['SCRIPT','STYLE','DIALOG'].includes(sibling.tagName)){inerted.set(sibling,sibling.inert);sibling.inert=true}branch=branch.parentElement;if(branch===document.body)break}
    if(!next.contains(document.activeElement)){
      const title=next.querySelector<HTMLElement>('h1,h2,h3')
      if(title){title.tabIndex=-1;title.focus({preventScroll:true})}else(focusable(next)[0]||next).focus({preventScroll:true})
    }
  }
  function keydown(event:KeyboardEvent){
    if(!active||event.defaultPrevented||event.isComposing)return
    if(event.ctrlKey&&event.key==='Enter'&&!event.repeat){
      const submit=active.querySelector<HTMLButtonElement>('button[data-quick-submit]:not(:disabled)')
      if(submit){event.preventDefault();submit.click();return}
    }
    if(event.key==='Escape'){
      const close=active.querySelector<HTMLButtonElement>('button[data-dismiss],button[aria-label="关闭"],button[aria-label="稍后处理"]')||Array.from(active.querySelectorAll<HTMLButtonElement>('button')).find(b=>b.textContent?.trim()==='关闭')
      if(close&&!close.disabled){event.preventDefault();close.click()}
    }else if(event.key==='Tab'){
      const options=focusable(active),first=options[0],last=options.at(-1)
      if(!first){event.preventDefault();active.tabIndex=-1;active.focus();return}
      if(event.shiftKey&&(!active.contains(document.activeElement)||document.activeElement===first||document.activeElement?.getAttribute('tabindex')==='-1')){event.preventDefault();last?.focus()}
      else if(!event.shiftKey&&(document.activeElement===last||!active.contains(document.activeElement))){event.preventDefault();first.focus()}
    }
  }
  const observer=new MutationObserver(sync)
  observer.observe(document.body,{childList:true,subtree:true,attributes:true,attributeFilter:['aria-modal']});document.addEventListener('keydown',keydown);sync()
  return()=>{observer.disconnect();document.removeEventListener('keydown',keydown);restoreBackground()}
}
