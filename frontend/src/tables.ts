/** Enhance wide business tables without changing printable markup. */
export function installTableBehavior(){
  const observed=new Set<Element>()
  const resize=new ResizeObserver(entries=>{
    for(const {target} of entries){
      const box=target.closest<HTMLElement>('.table-wrap')
      if(!box||box.closest('.print-only,.payroll-print-area'))continue
      const wide=box.scrollWidth>box.clientWidth+1
      box.classList.toggle('wide-table',wide)
      if(wide&&!box.hasAttribute('tabindex'))box.tabIndex=0
      box.classList.toggle('can-scroll',wide&&box.scrollLeft+box.clientWidth<box.scrollWidth-1)
    }
  })
  function track(){
    for(const el of observed)if(!el.isConnected){resize.unobserve(el);observed.delete(el)}
    document.querySelectorAll('.table-wrap,.table-wrap table').forEach(el=>{
      if(!observed.has(el)){observed.add(el);resize.observe(el)}
    })
  }
  const mutations=new MutationObserver(changes=>{
    if(changes.some(c=>[...c.addedNodes,...c.removedNodes].some(n=>n instanceof Element&&(n.matches('.table-wrap, table')||n.querySelector('.table-wrap,table')))))track()
  })
  mutations.observe(document.body,{childList:true,subtree:true})
  document.addEventListener('scroll',e=>{
    const box=e.target
    if(box instanceof HTMLElement&&box.matches('.wide-table'))box.classList.toggle('can-scroll',box.scrollLeft+box.clientWidth<box.scrollWidth-1)
  },true)
  document.addEventListener('click',e=>{
    const row=(e.target as Element).closest('.table-wrap tbody tr')
    if(!row)return
    row.closest('table')?.querySelector('tr.current-row')?.classList.remove('current-row')
    row.classList.add('current-row')
  },true)
  track()
}
