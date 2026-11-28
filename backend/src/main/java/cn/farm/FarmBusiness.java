package cn.farm;

import static cn.farm.Domain.*;
import static cn.farm.Store.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

/** Single-base business documents. Every mutation shares a transaction lock with harvest writes. */
@Service
public class FarmBusiness {
    final Store db; final Catalog catalog; final Pricing pricing; final Workload workload;
    static final Set<String> KINDS=Set.of("customer","delivery","return","loss","receipt","refund","credit","hold","review");
    public FarmBusiness(Store db,Catalog catalog,Pricing pricing,Workload workload){this.db=db;this.catalog=catalog;this.pricing=pricing;this.workload=workload;}
    public Map<String,Object> state(){return db.one("SELECT * FROM farm_state WHERE id=1");}
    public void lock(){db.one("SELECT * FROM farm_state WHERE id=1 FOR UPDATE");}
    public boolean enforced(){return flag(state().get("enforced"));}
    @SuppressWarnings("unchecked") Map<String,Object> map(Object x){if(!(x instanceof Map))throw new Problem(400,"数据格式不正确");return new LinkedHashMap<>((Map<String,Object>)x);}
    @SuppressWarnings("unchecked") List<Map<String,Object>> array(Map<String,Object> m,String k){Object x=m.get(k);if(x==null)return new ArrayList<>();if(!(x instanceof List<?> l)||l.size()>500)throw new Problem(400,"明细格式或数量无效");return l.stream().map(this::map).toList();}
    BigDecimal n(Object x){try{var b=new BigDecimal(Objects.toString(x,"0"));if(b.signum()<0||b.scale()>6||b.compareTo(new BigDecimal("1000000000"))>0)throw new Exception();return b;}catch(Exception e){throw new Problem(400,"数量／金额应为非负数，最多六位小数");}}
    BigDecimal money(Object x){BigDecimal b=n(x);if(b.scale()>2)throw new Problem(400,"金额最多两位小数");return b.setScale(2);}
    BigDecimal positive(Object x){var b=n(x);if(b.signum()<=0)throw new Problem(400,"数量／金额必须大于零");return b;}
    BigDecimal areaValue(Object value,String field,boolean requiredPositive){
        try{var result=n(value);if(requiredPositive&&result.signum()<=0)throw new Problem(400,"");return result;}
        catch(Problem error){throw new Problem(400,field+(requiredPositive?"应大于零":"应为非负数")+"，最多六位小数，且不超过10亿平方米");}
    }
    String required(Map<String,Object> m,String k){String s=str(m,k).trim();if(s.isEmpty()||s.length()>1000)throw new Problem(400,"请填写有效的"+k);return s;}
    LocalDate day(Object x){try{LocalDate d=LocalDate.parse(Objects.toString(x,""));if(d.isBefore(LocalDate.of(2000,1,1))||d.isAfter(LocalDate.now(ZoneId.of("Asia/Shanghai"))))throw new Exception();return d;}catch(Exception e){throw new Problem(400,"请填写有效实际日期，不得为未来日期");}}
    boolean live(Map<String,Object> m){return !flag(m.get("void"));}
    public List<Map<String,Object>> documents(String kind){checkKind(kind);if("layout".equals(kind))throw new Problem(410,"农场平面图已移除");if(!KINDS.contains(kind))throw new Problem(404,"未知业务类型");return db.rows("SELECT * FROM farm_document WHERE kind=? ORDER BY created_at,id",kind).stream().map(this::decode).toList();}
    Map<String,Object> decode(Map<String,Object> row){var m=map(db.json.read(str(row,"body_json"),Map.class));m.put("id",row.get("id"));m.put("version",row.get("version"));m.put("actorId",row.get("actor_id"));m.put("updatedAt",row.get("updated_at"));return m;}
    public Map<String,Object> doc(String kind,String id){checkKind(kind);return decode(db.one("SELECT * FROM farm_document WHERE kind=? AND id=?",kind,id));}
    List<Map<String,Object>> active(String kind){return documents(kind).stream().filter(this::live).toList();}
    void write(String kind,String entity,Map<String,Object> body,Actor a){
        var previous=db.rows("SELECT * FROM farm_document WHERE id=?",entity);
        if(previous.isEmpty())db.jdbc.update("INSERT INTO farm_document(id,kind,body_json,actor_id) VALUES(?,?,?,?)",entity,kind,db.json.write(body),a.id());
        else db.jdbc.update("UPDATE farm_document SET body_json=?,actor_id=?,version=version+1,updated_at=CURRENT_TIMESTAMP WHERE id=?",db.json.write(body),a.id(),entity);
    }
    public Object command(Map<String,Object> request,Actor a){
        checkKind(Objects.toString(request.get("kind"),""));
        if(Set.of("plot-map","layout").contains(Objects.toString(request.get("kind"),"")))throw new Problem(410,"农场平面图已移除");
        if("plot".equals(request.get("kind")))return savePlot(request,a);
        String command=required(request,"operationId"),kind=required(request,"kind"),entity=required(request,"id");
        try{UUID.fromString(command);UUID.fromString(entity);}catch(Exception e){throw new Problem(400,"业务标识无效");}
        if(!KINDS.contains(kind))throw new Problem(400,"未知业务类型");
        String hash=Auth.hash(db.json.write(request));
        return db.tx.execute(status->{
            lock();if(!Objects.equals(request.get("epoch"),state().get("epoch")))throw new Problem(409,"数据已重置，请重新加载");
            var receipts=db.rows("SELECT * FROM farm_command WHERE id=?",command);
            if(!receipts.isEmpty()){var r=receipts.getFirst();if(!a.id().equals(str(r,"actor_id"))||!hash.equals(str(r,"request_hash")))throw new Problem(409,"操作ID已用于其他内容");return db.json.read(str(r,"result_json"),Map.class);}
            var rows=db.rows("SELECT * FROM farm_document WHERE id=?",entity);Map<String,Object> old=rows.isEmpty()?null:decode(rows.getFirst());
            if(old!=null){if(!kind.equals(str(rows.getFirst(),"kind")))throw new Problem(409,"编号属于其他业务");if(!Objects.equals(n(request.get("version")).intValue(),((Number)old.get("version")).intValue()))throw new Problem(409,"记录已更新，请刷新后核对");required(request,"reason");}
            Map<String,Object> body=map(request.get("body"));if(flag(body.get("void"))&&old!=null){body=new LinkedHashMap<>(old);body.put("void",true);}body.remove("id");body.remove("version");
            validate(kind,entity,body,old,a);
            write(kind,entity,body,a);
            validateStockChanges(kind,entity,old,body);
            if(Set.of("delivery","return").contains(kind))for(var customer:documents("customer"))account(str(customer,"id"),"");
            if(Set.of("delivery","return","receipt","refund","credit").contains(kind))normalizeAllocations(a);
            db.audit(a,"FARM_"+kind.toUpperCase(),entity,old,body,str(request,"reason"));
            Map<String,Object> result=Map.of("ok",true,"document",doc(kind,entity));
            db.jdbc.update("INSERT INTO farm_command VALUES(?,?,?,?)",command,a.id(),hash,db.json.write(result));return result;
        });
    }
    /** Maintain real plot profiles independently of retired geometry. */
    Object savePlot(Map<String,Object> request,Actor actor){
        if(!Set.of("ADMIN","RECORDER").contains(actor.role()))throw new Problem(403,"无地块维护权限");
        String operation=required(request,"operationId"),plotId=required(request,"id");
        try{UUID.fromString(operation);UUID.fromString(plotId);}catch(Exception e){throw new Problem(400,"地块标识无效");}
        String hash=Auth.hash(db.json.write(request));
        return db.tx.execute(status->{
            lock();if(!Objects.equals(request.get("epoch"),state().get("epoch")))throw new Problem(409,"数据已重置，请重新加载");
            var receipts=db.rows("SELECT * FROM farm_command WHERE id=?",operation);
            if(!receipts.isEmpty()){
                var receipt=receipts.getFirst();
                if(!actor.id().equals(str(receipt,"actor_id"))||!hash.equals(str(receipt,"request_hash")))throw new Problem(409,"操作ID已用于其他内容");
                return db.json.read(str(receipt,"result_json"),Map.class);
            }
            var body=map(request.get("body"));String name=required(body,"name").trim();
            if(name.length()>80)throw new Problem(400,"地块名称最多80字");
            BigDecimal area=areaValue(body.get("area"),"地块实际面积",true);
            if(db.exists("SELECT id FROM farm_plot WHERE name=? AND id<>?",name,plotId))throw new Problem(409,"地块名称已存在，请修改原地块");
            var plots=db.rows("SELECT * FROM farm_plot WHERE id=? FOR UPDATE",plotId);
            Map<String,Object> before=plots.isEmpty()?null:plots.getFirst();
            if(before!=null){
                if(!flag(before.get("active")))throw new Problem(409,"地块已停用，请联系老板核对");
                checkRevision(request.get("version"),before.get("revision"));required(request,"reason");
            }
            else if(request.get("version")!=null)throw new Problem(409,"地块已变化，请刷新核对");
            if(before==null)db.jdbc.update("INSERT INTO farm_plot(id,name,active,area_m2) VALUES(?,?,TRUE,?)",plotId,name,area);
            else db.jdbc.update("UPDATE farm_plot SET name=?,area_m2=?,revision=revision+1 WHERE id=?",name,area,plotId);
            var plot=db.one("SELECT * FROM farm_plot WHERE id=?",plotId);
            db.audit(actor,"FARM_PLOT",plotId,before,plot,str(request,"reason"));
            Map<String,Object> result=Map.of("ok",true,"plot",plot);
            db.jdbc.update("INSERT INTO farm_command VALUES(?,?,?,?)",operation,actor.id(),hash,db.json.write(result));return result;
        });
    }
    void checkRevision(Object requested,Object actual){
        try{if(requested==null||new BigDecimal(requested.toString()).intValueExact()!=((Number)actual).intValue())throw new Exception();}
        catch(Exception e){throw new Problem(409,"资料已更新，请刷新后核对，未覆盖他人的修改");}
    }
    void reference(String kind,String id){var m=doc(kind,id);if(!live(m)||Boolean.FALSE.equals(m.get("active")))throw new Problem(400,"关联资料已停用或作废");}
    void validate(String kind,String entity,Map<String,Object> b,Map<String,Object> old,Actor a){
        if(flag(b.get("void"))){if(old==null)throw new Problem(400,"不能新增作废记录");if(kind.equals("customer"))throw new Problem(400,"请停用或更正该资料，不删除历史");
            return;}
        if(db.json.write(b).length()>600000)throw new Problem(400,"业务内容过大");
        Object photoData=b.get("photos");if(photoData!=null){if(!(photoData instanceof List<?> photos)||photos.size()>3)throw new Problem(400,"最多三张照片");for(Object photo:photos){String image=Objects.toString(photo,"");if(image.length()>180000||!image.matches("data:image/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+"))throw new Problem(400,"照片格式或大小无效");}}
        switch(kind){
            case "customer"->{required(b,"name");b.put("code",old==null?"C-"+entity.substring(0,8):old.get("code"));}
            case "delivery"->{reference("customer",required(b,"customerId"));LocalDate date=day(b.get("date"));var lines=array(b,"lines");if(lines.isEmpty())throw new Problem(400,"请选择采收批次与数量");var ids=new HashSet<String>();for(var l:lines){String line=str(l,"lineId");if(line.isBlank())line=id();if(!ids.add(line))throw new Problem(400,"送货明细编号重复");l.put("lineId",line);l.put("lotId",canonicalLotId(required(l,"lotId")));Map<String,Object> lot=lot(str(l,"lotId"));if(LocalDate.parse(str(lot,"date")).isAfter(date))throw new Problem(400,"不能在采摘之前送货");String u=required(l,"stockUnit");if(!Set.of("kg","piece").contains(u))throw new Problem(400,"请选择实际出库单位");BigDecimal stock=positive(l.get("stockQty")),sale=positive(l.get("saleQty"));if(held(str(l,"lotId"))&&(old==null||array(old,"lines").stream().noneMatch(x->str(x,"lineId").equals(str(l,"lineId"))&&str(x,"lotId").equals(str(l,"lotId"))&&n(x.get("stockQty")).compareTo(stock)>=0)))throw new Problem(409,"该批次暂停送货，请先核对处理");String unit=required(l,"saleUnit");if(!Set.of("kg","jin","piece").contains(unit))throw new Problem(400,"销售单位无效");if(unit.equals(u)&&sale.compareTo(stock)!=0||u.equals("kg")&&unit.equals("jin")&&sale.compareTo(stock.multiply(new BigDecimal("2")))!=0)throw new Problem(400,"相同重量／筐数不能填写两份不同数量");if(l.get("price")!=null&&!str(l,"price").isBlank()){BigDecimal price=n(l.get("price"));if(price.scale()>4)throw new Problem(400,"单价最多四位小数");l.put("amount",sale.multiply(price).setScale(2,RoundingMode.HALF_UP));}else {l.put("price",null);l.put("amount",null);}}
                b.put("lines",lines);b.put("code",old==null?"D-"+entity.substring(0,8):old.get("code"));
                if(old!=null&&!str(old,"customerId").equals(str(b,"customerId"))&&hasMoneyFor(entity))throw new Problem(409,"已有收款抵扣，请先核对原客户账目再改客户");
            }
            case "return"->{var delivery=doc("delivery",required(b,"deliveryId"));if(!live(delivery))throw new Problem(400,"原送货单已作废");if(day(b.get("date")).isBefore(LocalDate.parse(str(delivery,"date"))))throw new Problem(400,"退货日期不能早于送货日期");required(b,"reason");BigDecimal suggested=BigDecimal.ZERO;boolean priced=true;var lines=array(b,"lines");if(lines.isEmpty())throw new Problem(400,"请填写退回明细");var seen=new HashSet<String>();for(var l:lines){String source=required(l,"lineId");if(!seen.add(source))throw new Problem(400,"退货明细重复");var dl=array(delivery,"lines").stream().filter(r->source.equals(str(r,"lineId"))).findFirst().orElseThrow(()->new Problem(400,"原送货明细不存在"));BigDecimal qty=positive(l.get("quantity")),prior=BigDecimal.ZERO;for(var ret:active("return"))if(!entity.equals(str(ret,"id"))&&str(b,"deliveryId").equals(str(ret,"deliveryId")))for(var item:array(ret,"lines"))if(source.equals(str(item,"lineId")))prior=prior.add(n(item.get("quantity")));if(qty.add(prior).compareTo(n(dl.get("stockQty")))>0)throw new Problem(409,"退回数量不能超过原送出数量");if(!Set.of("PENDING","GOOD","LOSS").contains(required(l,"disposition")))throw new Problem(400,"请选择退货核对结果");l.put("lotId",dl.get("lotId"));l.put("stockUnit",dl.get("stockUnit"));if(dl.get("amount")==null)priced=false;else suggested=suggested.add(n(dl.get("amount")).multiply(qty).divide(n(dl.get("stockQty")),12,RoundingMode.HALF_UP));}
                b.put("customerId",delivery.get("customerId"));b.put("lines",lines);if(b.get("amount")==null||str(b,"amount").isBlank())b.put("amount",priced?suggested.setScale(2,RoundingMode.HALF_UP):null);else money(b.get("amount"));
            }
            case "loss"->{b.put("lotId",canonicalLotId(required(b,"lotId")));var source=lot(required(b,"lotId"));if(day(b.get("date")).isBefore(LocalDate.parse(str(source,"date"))))throw new Problem(400,"损耗日期不能早于采摘日期");required(b,"reason");if(!Set.of("kg","piece").contains(required(b,"stockUnit")))throw new Problem(400,"请选择实际损耗单位");positive(b.get("quantity"));}
            case "receipt","refund","credit"->{String customer=required(b,"customerId");if(old!=null&&!customer.equals(str(old,"customerId")))throw new Problem(409,"请保留原客户并核对款项，不直接转移已登记收退款");reference("customer",customer);day(b.get("date"));BigDecimal amount=money(positive(b.get("amount")));if(!kind.equals("credit"))required(b,"method");if(kind.equals("refund")){required(b,"reason");if(amount.compareTo(n(account(customer,entity).get("over")))>0)throw new Problem(409,"退款不能超过尚未处理的多收金额");}else if(kind.equals("credit")){required(b,"reason");if(amount.compareTo(n(account(customer,entity).get("over")))>0)throw new Problem(409,"抵扣不能超过尚未处理的多收金额");}
                if(!kind.equals("refund")){var alloc=array(b,"allocations");if(flag(b.get("pending"))){if(!alloc.isEmpty())throw new Problem(400,"待核对收款不能同时抵扣账款");}else{var acc=account(customer,entity);@SuppressWarnings("unchecked") var orders=(List<Map<String,Object>>)acc.get("orders");orders=orders.stream().filter(o->!flag(o.get("pending"))).toList();if(alloc.isEmpty()){BigDecimal remaining=amount;var automatic=new ArrayList<Map<String,Object>>();for(var order:orders){BigDecimal use=remaining.min(n(order.get("unpaid")));if(use.signum()>0){automatic.add(Map.of("deliveryId",order.get("id"),"amount",use));remaining=remaining.subtract(use);}}alloc=automatic;}
                    BigDecimal sum=BigDecimal.ZERO;var seen=new HashSet<String>();for(var l:alloc){String order=required(l,"deliveryId");if(!seen.add(order))throw new Problem(400,"同单抵扣重复");var o=orders.stream().filter(r->order.equals(str(r,"id"))).findFirst().orElseThrow(()->new Problem(400,"请选择该客户已定价送货单"));BigDecimal use=money(positive(l.get("amount")));if(use.compareTo(n(o.get("unpaid")))>0)throw new Problem(409,"抵扣超过该单未收金额");sum=sum.add(use);}if(sum.compareTo(amount)>0||kind.equals("credit")&&sum.compareTo(amount)!=0)throw new Problem(400,"抵扣分配金额与本次金额不一致");b.put("allocations",alloc);}}
            }
            case "hold"->{b.put("lotId",canonicalLotId(required(b,"lotId")));String lotId=required(b,"lotId");lot(lotId);for(var h:documents("hold"))if(!entity.equals(str(h,"id"))&&lotId.equals(str(h,"lotId")))throw new Problem(409,"该批次已有暂停状态，请修改原状态");required(b,"reason");if(!flag(b.get("paused")))required(b,"resolution");}
            case "review"->{required(b,"key");required(b,"fingerprint");required(b,"resolution");}
            default->throw new Problem(400,"未知业务类型");
        }
    }
    boolean hasMoneyFor(String delivery){for(String kind:List.of("receipt","credit"))for(var r:active(kind))if(array(r,"allocations").stream().anyMatch(l->delivery.equals(str(l,"deliveryId"))))return true;return false;}
    public void checkKind(String kind){if(Set.of("batch","activity","expense","costs").contains(kind))throw new Problem(410,"种植、农事及生产费用管理已移除");}
    public void validateHarvest(Operation op,String product,LocalDate date){
        if((enforced()||op.epoch()!=null)&&!Objects.equals(op.epoch(),state().get("epoch")))throw new Problem(409,"数据已重置，请重新加载，旧记录已作废");
    }
    public static String lotKey(String plot,String product,String date){return plot+"~"+product+"@"+date;}
    public String canonicalLotId(String id){var aliases=db.rows("SELECT lot_id FROM harvest_lot_alias WHERE legacy_id=?",id);return aliases.isEmpty()?id:str(aliases.getFirst(),"lot_id");}
    Map<String,Object> emptyLot(String key){
        String[] date=key.split("@",-1),source=date.length==2?date[0].split("~",-1):new String[0];
        if(source.length!=2||source[1].isBlank())throw new Problem(409,"采收来源编号无效");
        try{LocalDate.parse(date[1]);}catch(Exception e){throw new Problem(409,"采收日期无效");}
        String plot=source[0],product=source[1];
        var m=new LinkedHashMap<String,Object>();m.put("id",key);m.put("plotId",plot);m.put("productId",product);m.put("date",date[1]);
        String pn=plot.isBlank()?"未指定地块":str(db.one("SELECT name FROM farm_plot WHERE id=?",plot),"name");
        m.put("plotName",pn);m.put("productName",str(db.one("SELECT name FROM product WHERE id=?",product),"name"));m.put("sourceName",pn+" · "+m.get("productName"));
        m.put("kg",BigDecimal.ZERO);m.put("piece",BigDecimal.ZERO);return m;
    }
    public List<Map<String,Object>> lots(){
        var deliveries=active("delivery");var returns=active("return");var losses=active("loss");var holds=active("hold");var ruleIndex=new HashMap<String,Rule>();
        var values=new LinkedHashMap<String,Map<String,Object>>();
        var allocations=db.rows("SELECT p.inputs_json,p.plot_id,r.work_date,r.product_id FROM record_plot p JOIN harvest_record r ON r.id=p.record_id WHERE r.deleted=FALSE ORDER BY r.work_date,r.id");
        allocations.addAll(db.rows("SELECT r.inputs_json,'' AS plot_id,r.work_date,r.product_id FROM harvest_record r WHERE r.deleted=FALSE AND NOT EXISTS(SELECT 1 FROM record_plot p WHERE p.record_id=r.id) ORDER BY r.work_date,r.id"));
        for(var r:allocations){
            String date=str(r,"work_date"),key=lotKey(str(r,"plot_id"),str(r,"product_id"),date);var lot=values.computeIfAbsent(key,this::emptyLot);
            Rule rule=ruleIndex.computeIfAbsent(str(r,"product_id")+"@"+date,k->catalog.rule(str(r,"product_id"),LocalDate.parse(date)));Inputs in=workload.normalize(db.json.read(str(r,"inputs_json"),Inputs.class),rule);
            if(rule.mode().equals("ALLOCATE"))lot.put("kg",n(lot.get("kg")).add(in.totalWeight()));else for(var stage:rule.stages()){String unit=stage.type().equals("WEIGHT")?"kg":"piece";lot.put(unit,n(lot.get(unit)).add(in.quantities().getOrDefault(stage.key(),BigDecimal.ZERO)));}
        }
        for(String kind:List.of("delivery","loss","hold"))for(var d:kind.equals("delivery")?deliveries:kind.equals("loss")?losses:holds)for(var l:kind.equals("delivery")?array(d,"lines"):List.of(d)){
            String key=canonicalLotId(str(l,"lotId"));values.computeIfAbsent(key,this::emptyLot);
        }
        for(var lot:values.values()){
            BigDecimal kg=n(lot.get("kg")),piece=n(lot.get("piece"));lot.put("harvestKg",kg);lot.put("harvestPiece",piece);
            String key=str(lot,"id");for(var d:deliveries)for(var l:array(d,"lines"))if(key.equals(str(l,"lotId"))){if(str(l,"stockUnit").equals("kg"))kg=kg.subtract(n(l.get("stockQty")));else piece=piece.subtract(n(l.get("stockQty")));}
            for(var ret:returns)for(var l:array(ret,"lines"))if(key.equals(str(l,"lotId"))&&str(l,"disposition").equals("GOOD")){if(str(l,"stockUnit").equals("kg"))kg=kg.add(n(l.get("quantity")));else piece=piece.add(n(l.get("quantity")));}
            for(var loss:losses)if(key.equals(str(loss,"lotId"))){if(str(loss,"stockUnit").equals("kg"))kg=kg.subtract(n(loss.get("quantity")));else piece=piece.subtract(n(loss.get("quantity")));}
            lot.put("kg",kg);lot.put("piece",piece);lot.put("shortage",kg.signum()<0||piece.signum()<0);lot.put("paused",holds.stream().anyMatch(h->key.equals(str(h,"lotId"))&&flag(h.get("paused"))));
        }return new ArrayList<>(values.values());
    }
    public Map<String,Object> lot(String id){String key=canonicalLotId(id);return lots().stream().filter(l->key.equals(str(l,"id"))).findFirst().orElseThrow(()->new Problem(404,"采收批次不存在或没有有效采摘量"));}
    boolean held(String lot){return active("hold").stream().anyMatch(h->lot.equals(str(h,"lotId"))&&flag(h.get("paused")));}
    void validateStockChanges(String kind,String entity,Map<String,Object> old,Map<String,Object> body){
        if(!Set.of("delivery","return","loss").contains(kind))return;
        var deltas=new HashMap<String,BigDecimal>();
        for(var entry:List.of(new AbstractMap.SimpleEntry<>(body,BigDecimal.ONE),new AbstractMap.SimpleEntry<>(old==null?Map.<String,Object>of():old,BigDecimal.ONE.negate()))){var b=entry.getKey();if(b.isEmpty()||!live(b))continue;for(var l:kind.equals("loss")?List.of(b):array(b,"lines")){if(kind.equals("return")&&!str(l,"disposition").equals("GOOD"))continue;String key=str(l,"lotId")+"|"+str(l,"stockUnit");BigDecimal v=n(l.get(kind.equals("delivery")?"stockQty":"quantity")).multiply(entry.getValue());if(kind.equals("return"))v=v.negate();deltas.merge(key,v,BigDecimal::add);}}
        for(var lot:lots())for(String unit:List.of("kg","piece"))if(deltas.getOrDefault(str(lot,"id")+"|"+unit,BigDecimal.ZERO).signum()>0&&new BigDecimal(str(lot,unit)).signum()<0)throw new Problem(409,"批次剩余量不足，请先核对采摘、送货和损耗");
        for(var ret:active("return")){var d=doc("delivery",str(ret,"deliveryId"));if(!live(d))throw new Problem(409,"该送货已有退货记录，请先核对关联退货");for(var l:array(ret,"lines")){String line=str(l,"lineId");var dl=array(d,"lines").stream().filter(x->line.equals(str(x,"lineId"))).findFirst().orElseThrow(()->new Problem(409,"该明细已有退货，不能删除原明细"));BigDecimal sum=BigDecimal.ZERO;for(var rr:active("return"))if(str(rr,"deliveryId").equals(str(ret,"deliveryId")))for(var rl:array(rr,"lines"))if(line.equals(str(rl,"lineId")))sum=sum.add(n(rl.get("quantity")));if(sum.compareTo(n(dl.get("stockQty")))>0||!str(l,"lotId").equals(str(dl,"lotId"))||!str(l,"stockUnit").equals(str(dl,"stockUnit")))throw new Problem(409,"更正与已有退货来源或数量冲突");}}
    }

    public Map<String,Object> account(String customer,String exclude){
        var returnRows=active("return");var receiptRows=active("receipt");var refundRows=active("refund");var creditRows=active("credit");
        var orders=new ArrayList<Map<String,Object>>();BigDecimal sales=BigDecimal.ZERO,returns=BigDecimal.ZERO,pending=BigDecimal.ZERO,received=BigDecimal.ZERO,refunded=BigDecimal.ZERO;
        for(var d:active("delivery"))if(customer.equals(str(d,"customerId"))&&!str(d,"id").equals(exclude)){
            BigDecimal amount=BigDecimal.ZERO;boolean unpriced=false;for(var l:array(d,"lines")){if(l.get("amount")==null)unpriced=true;else amount=amount.add(n(l.get("amount")));}
            BigDecimal ret=BigDecimal.ZERO;for(var r:returnRows)if(!str(r,"id").equals(exclude)&&str(d,"id").equals(str(r,"deliveryId"))&&r.get("amount")!=null)ret=ret.add(n(r.get("amount")));
            if(ret.compareTo(amount)>0&&!unpriced)throw new Problem(409,"退货金额超过当前原单金额，请核对退货或销售价格");
            var o=new LinkedHashMap<String,Object>();o.put("id",d.get("id"));o.put("date",d.get("date"));o.put("amount",amount);o.put("returnAmount",ret);o.put("pending",unpriced);o.put("due",amount.subtract(ret).max(BigDecimal.ZERO));o.put("paid",BigDecimal.ZERO);o.put("unpaid",amount.subtract(ret).max(BigDecimal.ZERO));orders.add(o);sales=sales.add(amount);returns=returns.add(ret);
        }
        orders.sort(Comparator.comparing(o->str(o,"date")+str(o,"id")));
        for(var r:receiptRows)if(customer.equals(str(r,"customerId"))&&!str(r,"id").equals(exclude)){received=received.add(n(r.get("amount")));if(flag(r.get("pending")))pending=pending.add(n(r.get("amount")));}
        for(var r:refundRows)if(customer.equals(str(r,"customerId"))&&!str(r,"id").equals(exclude))refunded=refunded.add(n(r.get("amount")));
        BigDecimal budget=received.subtract(pending).subtract(refunded).max(BigDecimal.ZERO),applied=BigDecimal.ZERO;
        for(String kind:List.of("receipt","credit"))for(var r:kind.equals("receipt")?receiptRows:creditRows)if(customer.equals(str(r,"customerId"))&&!str(r,"id").equals(exclude)&&!flag(r.get("pending")))for(var l:array(r,"allocations")){
            var matches=orders.stream().filter(o->str(o,"id").equals(str(l,"deliveryId"))&&!flag(o.get("pending"))).toList();if(matches.isEmpty())continue;var o=matches.getFirst();BigDecimal use=n(l.get("amount")).min(n(o.get("unpaid"))).min(budget);o.put("paid",n(o.get("paid")).add(use));o.put("unpaid",n(o.get("unpaid")).subtract(use));budget=budget.subtract(use);applied=applied.add(use);
        }
        BigDecimal due=BigDecimal.ZERO;for(var o:orders)if(!flag(o.get("pending")))due=due.add(n(o.get("unpaid")));
        var result=new LinkedHashMap<String,Object>();result.put("customerId",customer);result.put("orders",orders);result.put("sales",sales);result.put("returns",returns);result.put("received",received);result.put("refunded",refunded);result.put("pendingReceipt",pending);result.put("unpaid",due);result.put("over",budget);result.put("pendingOrders",orders.stream().filter(o->flag(o.get("pending"))).count());result.put("financialConflict",refunded.compareTo(received.subtract(pending))>0);return result;
    }
    /** Release only allocations no longer supported by actual amounts; never auto-use old overreceipts. */
    void normalizeAllocations(Actor actor){
        for(var customer:documents("customer")){
            String cid=str(customer,"id");var account=account(cid,"");@SuppressWarnings("unchecked") var orders=(List<Map<String,Object>>)account.get("orders");var remaining=new HashMap<String,BigDecimal>();for(var o:orders)if(!flag(o.get("pending")))remaining.put(str(o,"id"),n(o.get("due")));
            BigDecimal budget=n(account.get("received")).subtract(n(account.get("pendingReceipt"))).subtract(n(account.get("refunded"))).max(BigDecimal.ZERO);
            for(String kind:List.of("receipt","credit"))for(var payment:active(kind)){
                if(!cid.equals(str(payment,"customerId"))||flag(payment.get("pending")))continue;
                var next=new ArrayList<Map<String,Object>>();boolean changed=false;
                for(var line:array(payment,"allocations")){String order=str(line,"deliveryId");BigDecimal requested=n(line.get("amount")),use=requested.min(remaining.getOrDefault(order,BigDecimal.ZERO)).min(budget);if(use.signum()>0)next.add(Map.of("deliveryId",order,"amount",use));if(use.compareTo(requested)!=0)changed=true;remaining.computeIfPresent(order,(k,v)->v.subtract(use));budget=budget.subtract(use);}
                if(changed){var body=new LinkedHashMap<>(payment);body.put("allocations",next);write(kind,str(payment,"id"),body,actor);db.audit(actor,"FARM_ALLOCATION_REBALANCE",str(payment,"id"),payment,body,"金额更正后校正原抵扣，实际收退款不变，剩余多收不自动使用");}
            }
        }
    }
    public List<Map<String,Object>> accounts(){return documents("customer").stream().map(c->{var a=account(str(c,"id"),"");a.put("name",c.get("name"));a.put("code",c.get("code"));return a;}).toList();}
    public List<Map<String,Object>> issues(){
        var result=new ArrayList<Map<String,Object>>();for(var l:lots())if(flag(l.get("shortage")))result.add(issue("SHORTAGE:"+l.get("id"),"批次数量对不上",l,false));
        for(var a:accounts())if(n(a.get("over")).signum()>0||flag(a.get("financialConflict")))result.add(issue("MONEY:"+a.get("customerId"),flag(a.get("financialConflict"))?"收退款需核对":"多收待处理",a,false));
        var records=db.rows("SELECT r.*,w.name AS worker_name FROM harvest_record r JOIN worker w ON w.id=r.worker_id WHERE r.deleted=FALSE ORDER BY r.work_date,r.id");
        for(var r:records){Rule rule=catalog.rule(str(r,"product_id"),LocalDate.parse(str(r,"work_date")));Inputs input=workload.normalize(db.json.read(str(r,"inputs_json"),Inputs.class),rule);String unit=rule.mode().equals("ALLOCATE")||rule.stages().stream().allMatch(s->s.type().equals("WEIGHT"))?"kg":rule.stages().stream().allMatch(s->s.type().equals("PIECE"))?"piece":"mixed";if(unit.equals("mixed"))continue;BigDecimal value=input.totalWeight()!=null?input.totalWeight():input.quantities().values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);var sample=new ArrayList<BigDecimal>();for(var p:records)if(str(p,"worker_id").equals(str(r,"worker_id"))&&str(p,"product_id").equals(str(r,"product_id"))&&str(p,"period").equals(str(r,"period"))&&str(p,"work_date").compareTo(str(r,"work_date"))<0&&LocalDate.parse(str(p,"work_date")).isAfter(LocalDate.parse(str(r,"work_date")).minusDays(31))){Rule pr=catalog.rule(str(p,"product_id"),LocalDate.parse(str(p,"work_date")));if(!pr.equals(rule))continue;Inputs pin=workload.normalize(db.json.read(str(p,"inputs_json"),Inputs.class),rule);sample.add(pin.totalWeight()!=null?pin.totalWeight():pin.quantities().values().stream().reduce(BigDecimal.ZERO,BigDecimal::add));}if(sample.size()<5)continue;sample.sort(BigDecimal::compareTo);BigDecimal median=sample.get(sample.size()/2);if(median.signum()>0&&(value.compareTo(median.multiply(new BigDecimal("3")))>0||value.compareTo(median.divide(new BigDecimal("3"),6,RoundingMode.HALF_UP))<0)){var context=new LinkedHashMap<>(r);context.put("quantity",value);context.put("median",median);context.put("sampleCount",sample.size());context.put("unit",unit);result.add(issue("QUANTITY:"+r.get("id"),"采摘量明显偏离近期同产品同单位记录",context,true));}}
        for(var r:records){Long count=db.jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_id=? AND action IN ('CORRECT_QUANTITY','UPDATE','MOVE_PLOT')",Long.class,r.get("id"));if(count!=null&&count>=3)result.add(issue("EDITS:"+r.get("id"),"采摘记录多次更正，请核对",r,true));}
        for(var r:db.rows("SELECT w.name AS worker_name,r.worker_id,r.work_date FROM harvest_record r JOIN worker w ON w.id=r.worker_id WHERE r.deleted=FALSE GROUP BY w.name,r.worker_id,r.work_date"))if(!db.exists("SELECT worker_id FROM daily_signature WHERE worker_id=? AND work_date=?",r.get("worker_id"),r.get("work_date")))result.add(issue("SIGN:"+r.get("worker_id")+":"+r.get("work_date"),"每日核对表待签字",r,false));
        return result;
    }
    Map<String,Object> issue(String key,String title,Map<String,Object> context,boolean dismissible){String fingerprint=Auth.hash(db.json.write(context));boolean reviewed=dismissible&&active("review").stream().anyMatch(r->key.equals(str(r,"key"))&&fingerprint.equals(str(r,"fingerprint")));return Map.of("id",key,"title",title,"context",context,"fingerprint",fingerprint,"dismissible",dismissible,"reviewed",reviewed);}
    public Object trace(String id){
        String key=canonicalLotId(id);var l=lot(key);
        var records=db.rows("SELECT DISTINCT r.id,r.work_date,r.period,r.product_id,w.code AS worker_code,w.name AS worker_name FROM harvest_record r JOIN worker w ON w.id=r.worker_id LEFT JOIN record_plot p ON p.record_id=r.id WHERE r.deleted=FALSE AND r.work_date=? AND r.product_id=? AND COALESCE(p.plot_id,'')=? ORDER BY w.code,r.period",l.get("date"),l.get("productId"),l.get("plotId"));
        return Map.of("lot",l,"harvests",records,"deliveries",documents("delivery").stream().filter(d->array(d,"lines").stream().anyMatch(x->key.equals(str(x,"lotId")))).toList(),"returns",documents("return").stream().filter(d->array(d,"lines").stream().anyMatch(x->key.equals(str(x,"lotId")))).toList(),"losses",documents("loss").stream().filter(d->key.equals(str(d,"lotId"))).toList());
    }
}
