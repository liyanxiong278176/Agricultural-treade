package cn.farm;

import static cn.farm.Domain.*;
import static cn.farm.Store.*;
import java.time.*;
import java.math.*;
import java.util.*;
import java.io.*;
import jakarta.servlet.http.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

@RestController
@RequestMapping("/api")
public class Api {
    final Auth auth;final Catalog catalog;final Ledger ledger;final Payroll payroll;final Pricing pricing;final Store db;final DailyReview daily;
    public Api(Auth auth,Catalog catalog,Ledger ledger,Payroll payroll,Pricing pricing,Store db,DailyReview daily){this.auth=auth;this.catalog=catalog;this.ledger=ledger;this.payroll=payroll;this.pricing=pricing;this.db=db;this.daily=daily;}
    record Login(String username,String password){} record Publish(String productId,LocalDate effectiveDate,Rule rule,String reason,String scope){} record Trial(Rule rule,Inputs inputs){}
    @GetMapping("/health") public Object health(){return Map.of("status","ok");}
    @PostMapping("/login") public Object login(@RequestBody Login body){return auth.login(body.username(),body.password());}
    @PostMapping("/logout") public Object logout(HttpServletRequest req){auth.actor(req);db.jdbc.update("DELETE FROM auth_session WHERE token_hash=?",Auth.hash(req.getHeader("Authorization").substring(7)));return Map.of("ok",true);}
    @GetMapping("/bootstrap") public Object bootstrap(HttpServletRequest req){return catalog.bootstrap(auth.actor(req));}
    @GetMapping("/users") public Object users(HttpServletRequest req){auth.admin(req);return db.rows("SELECT id,username,display_name,role,active FROM farm_user ORDER BY username");}
    @PostMapping("/catalog/{kind}") public Object save(@PathVariable String kind,@RequestBody Map<String,Object> body,HttpServletRequest req){Actor actor=auth.actor(req);if(!Set.of("baskets","plots","workers","groups").contains(kind)&&!actor.admin())throw new Problem(403,"只有老板可以维护该资料");return catalog.save(kind,body,actor);}
    @GetMapping("/rules/impact") public Object impact(@RequestParam String productId,@RequestParam LocalDate from,
            @RequestParam(required=false) LocalDate to,HttpServletRequest req){
        auth.admin(req);
        return db.one("SELECT COUNT(*) AS records,COUNT(DISTINCT worker_id) AS workers FROM harvest_record "+
                "WHERE product_id=? AND deleted=FALSE AND work_date BETWEEN ? AND ?",productId,from,to==null?LocalDate.of(9999,12,31):to);
    }
    @PostMapping("/rules/trial") public Object trial(@RequestBody Trial body,HttpServletRequest req){auth.admin(req);return pricing.calculate(body.rule(),body.inputs());}
    @PostMapping("/rules") public Object publish(@RequestBody Publish body,HttpServletRequest req){Actor a=auth.admin(req);if(body.effectiveDate()==null||body.effectiveDate().isBefore(LocalDate.of(2000,1,1)))throw new Problem(400,"规则生效日期无效");return catalog.publish(body.productId(),body.effectiveDate(),body.rule(),body.reason(),body.scope()==null?"FROM_DATE":body.scope(),a);}
    @GetMapping("/records") public Object records(@RequestParam String month,HttpServletRequest req){return ledger.list(auth.actor(req),month);}
    @GetMapping("/records/{id}/history") public Object history(@PathVariable String id,HttpServletRequest req){Actor a=auth.actor(req);var r=ledger.record(id);return db.rows("SELECT l.*,u.display_name AS actor_name FROM audit_log l JOIN farm_user u ON u.id=l.actor_id WHERE entity_id=? ORDER BY created_at,id",id);}
    @GetMapping("/daily") public Object daily(@RequestParam LocalDate date,HttpServletRequest req){return daily.day(date,auth.actor(req));}
    @PostMapping("/daily/sign") public Object sign(@RequestBody DailyReview.Signature body,HttpServletRequest req){return daily.sign(body,auth.actor(req));}
    @PostMapping("/daily/template") public Object template(@RequestBody DailyReview.Template body,HttpServletRequest req){return daily.saveTemplate(body,auth.admin(req));}
    record Estimate(String productId,LocalDate date,Inputs inputs,String recordId,Integer version,String mode,String groupId,String plotId){}
    /** Read-only estimate. Never seed allocations, issue a receipt or mutate an existing row. */
    @PostMapping("/records/estimate") public Quote estimate(@RequestBody Estimate input,HttpServletRequest req){
        auth.actor(req);
        if(input.date()==null||input.productId()==null)throw new Problem(400,"请选择产品与采摘日期");
        Rule rule=catalog.rule(input.productId(),input.date());
        Inputs total=ledger.workload.normalize(input.inputs(),rule);
        if(input.recordId()!=null&&!input.recordId().isBlank()){
            var record=ledger.record(input.recordId());
            if(!input.productId().equals(str(record,"product_id"))||!input.date().toString().equals(str(record,"work_date"))||
                !Objects.equals(input.version(),((Number)record.get("version")).intValue())||flag(record.get("deleted")))
                throw new Problem(409,"原记录已变化，请核对最新数据");
            if("ADD".equals(input.mode())){
                Inputs old=db.json.read(str(record,"inputs_json"),Inputs.class);
                total=ledger.workload.plus(ledger.workload.normalize(old,rule),total);
            }else if("CORRECT".equals(input.mode())){
                @SuppressWarnings("unchecked") var parts=(List<Map<String,Object>>)record.get("allocations");
                if(parts.isEmpty()){
                    @SuppressWarnings("unchecked") var groups=(List<Map<String,Object>>)record.get("groups");
                    parts=groups;
                }
                boolean found=parts.isEmpty()&&"".equals(input.groupId())&&"".equals(input.plotId());
                for(var part:parts){
                    if(str(part,"group_id").equals(input.groupId())&&str(part,"plot_id").equals(input.plotId())){found=true;continue;}
                    Inputs old=db.json.read(str(part,"inputs_json"),Inputs.class);
                    total=ledger.workload.plus(total,ledger.workload.normalize(old,rule));
                }
                if(!found)throw new Problem(400,"该班组地块没有已登记数量");
            }else throw new Problem(400,"请选择增加或更正");
        }
        return pricing.calculate(rule,total);
    }
    @PostMapping("/records/operate") public Object operate(@RequestBody Operation op,HttpServletRequest req){return ledger.apply(op,auth.actor(req));}
    @PostMapping("/sync") public Object sync(@RequestBody List<Operation> ops,HttpServletRequest req){
        Actor a=auth.actor(req);if(ops==null||ops.stream().anyMatch(Objects::isNull)||ops.size()>100)throw new Problem(400,"每批应为 0 至 100 项有效操作");
        List<Object> results=new ArrayList<>();for(Operation op:ops){try{results.add(Map.of("operationId",op.operationId(),"result",ledger.apply(op,a)));}catch(Problem e){results.add(Map.of("operationId",Objects.toString(op.operationId(),""),"result",Map.of("status","REJECTED","message",e.getMessage())));}}
        return results;
    }
    @GetMapping("/payroll") public Object payroll(@RequestParam String month,HttpServletRequest req){auth.actor(req);return payroll.preview(month);}
    @PostMapping("/payroll/reports") public Payroll.Report capturePayroll(@RequestBody Payroll.Capture capture,HttpServletRequest req){return payroll.capture(capture,auth.admin(req));}
    @GetMapping("/payroll/reports/{id}") public Payroll.Report payrollReport(@PathVariable String id,HttpServletRequest req){auth.actor(req);return payroll.report(id);}
    @PostMapping({"/payments","/payroll/{month}/confirm"}) public Object retiredPayrollOperation(HttpServletRequest req){
        auth.actor(req);throw new Problem(410,"工资付款登记已停用，请使用月度工资核对表");
    }
    @GetMapping("/audit") public Object audit(HttpServletRequest req){auth.admin(req);return db.rows("SELECT l.*,u.display_name AS actor_name FROM audit_log l JOIN farm_user u ON u.id=l.actor_id ORDER BY l.created_at DESC,l.id DESC LIMIT 500");}
    @GetMapping("/settlements/{id}/lines") public Object settlementLines(@PathVariable String id,HttpServletRequest req){auth.actor(req);return db.rows("SELECT l.*,w.name AS worker_name FROM settlement_line l JOIN worker w ON w.id=l.worker_id WHERE settlement_id=?",id);}
    @SuppressWarnings("unchecked")
    @GetMapping("/payroll/export") public ResponseEntity<byte[]> export(@RequestParam String month,@RequestParam Map<String,String> filters,HttpServletRequest req)throws IOException {
        auth.actor(req);
        try(var book=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var sheet=book.createSheet("工资汇总");String[] headers={"工号","姓名","采摘筐数","采摘公斤数","应发工资","签名","签字日期"};var head=sheet.createRow(0);for(int i=0;i<headers.length;i++)head.createCell(i).setCellValue(headers[i]);
            String search=filters.getOrDefault("q","").trim().toLowerCase(Locale.ROOT);
            var selected=payroll.rows(month).stream().filter(w->(w.name()+w.code()).toLowerCase(Locale.ROOT).contains(search)).toList();
            var selectedWorkers=new HashSet<String>();selected.forEach(w->selectedWorkers.add(w.workerId()));
            int n=1;for(var w:selected){
                var row=sheet.createRow(n++);row.createCell(0).setCellValue(w.code());row.createCell(1).setCellValue(w.name());
                row.createCell(2).setCellValue(w.pieces().doubleValue());row.createCell(3).setCellValue(w.weightKg().doubleValue());
                row.createCell(4).setCellValue(w.earned().doubleValue());row.createCell(5);row.createCell(6);
            }
            var total=sheet.createRow(n);total.createCell(0).setCellValue("应发合计");total.createCell(4).setCellValue(Payroll.total(selected).doubleValue());
            for(int i=0;i<headers.length;i++)sheet.setColumnWidth(i,i<2?4500:6000);sheet.createFreezePane(0,1);
            var details=book.createSheet("已确认结算快照");String[] dh={"结算ID","类型","工人","原记录ID","本次确认金额","确认时间","快照"};var dr=details.createRow(0);for(int i=0;i<dh.length;i++)dr.createCell(i).setCellValue(dh[i]);
            var rows=db.rows("SELECT l.*,s.kind,s.created_at,w.name AS worker_name FROM settlement_line l JOIN settlement s ON s.id=l.settlement_id JOIN worker w ON w.id=l.worker_id WHERE s.month_key=? ORDER BY s.created_at",month);int ix=1;for(var l:rows){if(!selectedWorkers.contains(str(l,"worker_id")))continue;var row=details.createRow(ix++);String[] dk={"settlement_id","kind","worker_name","record_id","amount","created_at","snapshot_json"};for(int i=0;i<dk.length;i++)row.createCell(i).setCellValue(Objects.toString(l.get(dk[i]),""));}for(int i=0;i<dh.length;i++)details.setColumnWidth(i,6000);
            book.write(out);return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=payroll-"+month+".xlsx").contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(out.toByteArray());
        }
    }
}
