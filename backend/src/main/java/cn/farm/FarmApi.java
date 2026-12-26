package cn.farm;

import static cn.farm.Domain.*;
import static cn.farm.Store.*;
import java.util.*;
import java.io.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

@RestController
@RequestMapping("/api/farm")
public class FarmApi {
    final FarmBusiness farm;final Auth auth;final DailyReview daily;final Payroll payroll;
    public FarmApi(FarmBusiness farm,Auth auth,DailyReview daily,Payroll payroll){this.farm=farm;this.auth=auth;this.daily=daily;this.payroll=payroll;}
    @PostMapping("/sheet")
    public ResponseEntity<byte[]> sheet(@RequestBody List<List<String>> rows,HttpServletRequest req)throws IOException{
        auth.actor(req);
        if(rows.size()>20000)throw new Problem(400,"请缩短导出日期范围");
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var sheet=book.createSheet("销售经营");
            int index=0;
            for(var values:rows){
                if(values.size()>16)throw new Problem(400,"列数超限");
                var row=sheet.createRow(index++);
                for(int i=0;i<values.size();i++){
                    var cell=row.createCell(i);cell.setCellValue(values.get(i));
                    if(index==1)sheet.setColumnWidth(i,256*(i==1?55:24));
                }
            }
            book.write(out);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM).body(out.toByteArray());
        }
    }
    @PostMapping("/operate") public Object operate(@RequestBody Map<String,Object> body,HttpServletRequest req){return farm.command(body,auth.actor(req));}
    List<Map<String,Object>> rows(String kind,Map<String,String> p,Actor actor){return switch(kind){case "plot"->farm.db.rows("SELECT * FROM farm_plot ORDER BY name,id");case "lots"->farm.lots();case "inventory"->farm.inventory();case "accounts"->farm.accounts();case "issues"->issues(actor);default->farm.documents(kind);};}
    @SuppressWarnings("unchecked")
    List<Map<String,Object>> issues(Actor actor){
        var result=new ArrayList<>(farm.issues());
        for(var month:farm.db.rows("SELECT DISTINCT SUBSTRING(CAST(work_date AS CHAR(10)),1,7) AS month_key FROM harvest_record WHERE deleted=FALSE")){
            String key=str(month,"month_key");try{payroll.rows(key);}
            catch(Problem e){result.add(farm.issue("PRICING:"+key,"工资计价需核对",Map.of("month",key,"reason",e.getMessage()),false));}
        }
        for(var date:farm.db.rows("SELECT DISTINCT work_date FROM daily_signature")){
            var view=(Map<String,Object>)daily.day(java.time.LocalDate.parse(str(date,"work_date")),actor);
            for(var worker:(List<Map<String,Object>>)view.get("workers"))if("RESIGN".equals(worker.get("status"))){var context=new LinkedHashMap<>(worker);context.remove("records");context.put("date",date.get("work_date"));result.add(farm.issue("RESIGN:"+worker.get("workerId")+":"+date.get("work_date"),"账目变化后需重新核对",context,false));}
        }return result;
    }
    List<Map<String,Object>> relatedLots(Map<String,Object> row,Map<String,Map<String,Object>> lots){
        var related=new ArrayList<Map<String,Object>>();
        for(var entry:List.of(row))if(!str(entry,"lotId").isBlank()){var lot=lots.get(farm.canonicalLotId(str(entry,"lotId")));if(lot!=null)related.add(lot);}
        for(var line:farm.array(row,"lines")){var lot=lots.get(farm.canonicalLotId(str(line,"lotId")));if(lot!=null)related.add(lot);}
        return related;
    }
    List<Map<String,Object>> filtered(String kind,Map<String,String> p,Actor actor){
        farm.checkKind(kind);String term=p.getOrDefault("q","").trim().toLowerCase(Locale.ROOT);if(term.length()>100)throw new Problem(400,"查询关键字最多100字");
        var selectedRows=rows(kind,p,actor);var lots=new HashMap<String,Map<String,Object>>();if(Set.of("delivery","return","loss","hold").contains(kind))farm.lots().forEach(l->lots.put(str(l,"id"),l));var customers=new HashMap<String,Map<String,Object>>();farm.documents("customer").forEach(c->customers.put(str(c,"id"),c));
        return selectedRows.stream().filter(r->!kind.equals("issues")||!p.getOrDefault("status","").equals("PENDING")||!Boolean.TRUE.equals(r.get("reviewed"))).filter(r->{
            var related=relatedLots(r,lots);
            for(String key:List.of("plotId","productId")){String selected=p.getOrDefault(key,"");if(!selected.isBlank()&&!selected.equals(str(r,kind.equals("plot")&&key.equals("plotId")?"id":key))&&related.stream().noneMatch(l->selected.equals(str(l,key))))return false;}
            String customer=p.getOrDefault("customerId","");if(!customer.isBlank()&&!customer.equals(kind.equals("customer")?str(r,"id"):str(r,"customerId")))return false;
            String date=str(r,"date");if(!date.isBlank()&&(!p.getOrDefault("from","").isBlank()&&date.compareTo(p.get("from"))<0||!p.getOrDefault("to","").isBlank()&&date.compareTo(p.get("to"))>0))return false;
            var c=customers.get(str(r,"customerId"));if(c!=null)r.put("customerName",c.get("name"));
            if(!related.isEmpty())r.put("sourceName",String.join("、",related.stream().map(l->str(l,"sourceName")).distinct().toList()));
            String search=farm.db.json.write(r)+" "+farm.db.json.write(related);return term.isBlank()||search.toLowerCase(Locale.ROOT).contains(term);
        }).toList();
    }
    @GetMapping("/list/{kind}") public Object list(@PathVariable String kind,@RequestParam Map<String,String> p,HttpServletRequest req){auth.actor(req);int size, page;try{size=Integer.parseInt(p.getOrDefault("size","20"));page=Integer.parseInt(p.getOrDefault("page","1"));if(size<1||size>100||page<1||page>1000000)throw new Exception();}catch(Exception e){throw new Problem(400,"分页参数无效");}var rows=filtered(kind,p,auth.actor(req));long start=(long)(page-1)*size;return Map.of("items",start>=rows.size()?List.of():rows.subList((int)start,(int)Math.min(start+size,rows.size())),"total",rows.size(),"page",page,"size",size);}
    @GetMapping("/all/{kind}") public Object all(@PathVariable String kind,@RequestParam Map<String,String> p,HttpServletRequest req){auth.actor(req);return filtered(kind,p,auth.actor(req));}
    @GetMapping("/trace") public Object trace(@RequestParam String lotId,HttpServletRequest req){auth.actor(req);return farm.trace(lotId);}
    @GetMapping("/context") public Object context(HttpServletRequest req){auth.actor(req);var m=new LinkedHashMap<String,Object>();m.put("state",farm.state());for(String kind:List.of("customer"))m.put(kind,farm.documents(kind));m.put("downloadedAt",java.time.Instant.now().toString());return m;}
    @GetMapping("/export/{kind}") public ResponseEntity<byte[]> export(@PathVariable String kind,@RequestParam Map<String,String> p,HttpServletRequest req)throws IOException{
        auth.actor(req);var rows=filtered(kind,p,auth.actor(req));
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var sheet=book.createSheet("业务明细");var keys=new LinkedHashSet<String>();rows.forEach(r->keys.addAll(r.keySet()));var head=sheet.createRow(0);int c=0;for(String key:keys)head.createCell(c++).setCellValue(label(key));int i=1;for(var item:rows){var row=sheet.createRow(i++);c=0;for(String key:keys){Object value=item.get(key);String text=value instanceof Map||value instanceof List?farm.db.json.write(value):Objects.toString(value,"");row.createCell(c++).setCellValue(text.length()>32000?text.substring(0,32000):text);}}for(c=0;c<keys.size();c++)sheet.setColumnWidth(c,6500);sheet.createFreezePane(0,1);
            var scope=book.createSheet("范围与说明");scope.createRow(0).createCell(0).setCellValue("生成时间："+java.time.Instant.now());scope.createRow(1).createCell(0).setCellValue("筛选条件："+farm.db.json.write(p));scope.createRow(2).createCell(0).setCellValue("全部匹配数据，共"+rows.size()+"条；不是仅当前页。金额及数量以业务单位为准。");book.write(out);return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=farm-"+kind+".xlsx").contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(out.toByteArray());
        }
    }
    String label(String key){return switch(key){case "name"->"名称";case "code"->"编号";case "date"->"实际日期";case "amount"->"金额（元）";case "unpaid"->"未收货款（元）";case "over"->"多收待处理（元）";case "labor"->"采摘人工成本（元）";case "other"->"其他生产费用（元）";case "sales"->"已登记销售金额（元）";case "cost"->"已登记成本（元）";case "difference"->"销售减已登记成本差额（元）";case "kg"->"公斤";case "piece"->"筐";case "lines"->"批次明细";case "orders"->"送货对账明细";default->key;};}
}
