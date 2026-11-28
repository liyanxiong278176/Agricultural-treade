type Row=Record<string,any>
export function filterFarmRows(kind:string,rows:Row[],filters:Record<string,string>,context:Record<string,Row[]>):Row[]{
  const lots=new Map((context.lots||[]).map(l=>[l.id,l]))
  const customers=new Map((context.customer||[]).map(c=>[c.id,c]))
  const term=(filters.q||'').trim().toLowerCase()
  return rows.filter(r=>{
    if(kind==='issues'&&filters.status==='PENDING'&&r.reviewed)return false
    const related=[r,...(r.lines||[])].map(e=>lots.get(e.lotId)).filter((l):l is Row=>!!l)
    for(const key of ['plotId','productId'])if(filters[key]&&r[key]!==filters[key]&&!related.some(l=>l[key]===filters[key]))return false
    if(filters.customerId&&(kind==='customer'?r.id:r.customerId)!==filters.customerId)return false
    if(r.date&&((filters.from&&r.date<filters.from)||(filters.to&&r.date>filters.to)))return false
    return !term||JSON.stringify([r,customers.get(r.customerId)?.name,...related]).toLowerCase().includes(term)
  })
}
