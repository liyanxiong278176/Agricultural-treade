package cn.farm;

import static cn.farm.Domain.*;
import static cn.farm.Store.*;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class Payroll {
    final Store db;
    final Ledger ledger;

    public Payroll(Store db, Ledger ledger) {
        this.db = db;
        this.ledger = ledger;
    }

    public record Capture(String id, String month, String fingerprint) {}
    public record ReportWorker(String workerId, String code, String name, BigDecimal pieces,
                               BigDecimal weightKg, BigDecimal earned, String workFingerprint, boolean resign) {}
    public record Report(String id, String month, int version, String generatedAt, String generatedBy,
                         List<ReportWorker> workers, BigDecimal total) {}
    private record Work(String recordId, String date, String period, String productId, BigDecimal pieces,
                        BigDecimal weightKg, BigDecimal amount) {}
    private record View(List<Map<String,Object>> lines, List<ReportWorker> workers, String fingerprint) {}
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private static class WorkerTotal {
        final String id;
        final String code;
        final String name;
        final List<Work> work = new ArrayList<>();
        BigDecimal pieces = ZERO;
        BigDecimal weightKg = ZERO;
        BigDecimal earned = ZERO.setScale(2);

        WorkerTotal(Map<String,Object> row) {
            id = str(row,"worker_id");
            code = str(row,"worker_code");
            name = str(row,"worker_name");
        }

        void add(Work entry) {
            work.add(entry);
            pieces = pieces.add(entry.pieces());
            weightKg = weightKg.add(entry.weightKg());
            earned = earned.add(entry.amount());
        }
    }

    static YearMonth month(String value) {
        try {
            if(value==null || !value.matches("[0-9]{4}-[0-9]{2}")) throw new DateTimeParseException("month", "", 0);
            return YearMonth.parse(value);
        } catch(DateTimeParseException e) {
            throw new Problem(400,"请选择有效的工资月份");
        }
    }

    private View calculate(YearMonth month, boolean includeLines) {
        var ids = db.rows("""
            SELECT id FROM harvest_record
            WHERE work_date>=? AND work_date<? AND deleted=FALSE
            ORDER BY work_date,period,product_id,id
            """,month.atDay(1),month.plusMonths(1).atDay(1));
        var totals = new HashMap<String,WorkerTotal>();
        List<Map<String,Object>> lines = new ArrayList<>();
        for(var id : ids) {
            var row = ledger.enrich(ledger.record(str(id,"id")));
            // A read-only preview can overlap a deletion; formal capture holds the month lock.
            if(flag(row.get("deleted"))) continue;
            if(row.containsKey("pricing_error")) {
                throw new Problem(409,"存在无法计价记录："+row.get("worker_name")+" "+row.get("work_date")+" "+row.get("pricing_error"));
            }
            Quote quote = (Quote) row.get("quote");
            Rule rule = (Rule) row.get("rule");
            BigDecimal pieces = ZERO;
            BigDecimal weightKg = ZERO;
            if("ALLOCATE".equals(rule.mode())) {
                Inputs input = db.json.read(str(row,"inputs_json"),Inputs.class);
                weightKg = ledger.pricing.kg(input.totalWeight(),input.weightUnit());
            } else {
                for(Part part : quote.parts()) {
                    if("PIECE".equals(part.type())) pieces = pieces.add(part.quantity());
                    else weightKg = weightKg.add(part.quantity());
                }
            }
            totals.computeIfAbsent(str(row,"worker_id"), key -> new WorkerTotal(row)).add(
                new Work(str(row,"id"),str(row,"work_date"),str(row,"period"),str(row,"product_id"),
                         pieces.stripTrailingZeros(),weightKg.stripTrailingZeros(),quote.amount()));
            if(includeLines) {
                BigDecimal historical = db.jdbc.queryForObject(
                    "SELECT COALESCE(SUM(amount),0) FROM settlement_line WHERE record_id=?",BigDecimal.class,row.get("id"));
                lines.add(Map.of("record",row,"amount",quote.amount(),"settled",historical,
                                 "delta",quote.amount().subtract(historical)));
            }
        }
        var workers = totals.values().stream()
            .sorted(Comparator.comparing((WorkerTotal w) -> w.code).thenComparing(w -> w.id))
            .map(w -> new ReportWorker(w.id,w.code,w.name,w.pieces,w.weightKg,w.earned,
                                      Auth.hash(db.json.write(w.work)),false))
            .toList();
        return new View(lines,workers,Auth.hash(db.json.write(workers)));
    }

    public Map<String,Object> preview(String value) {
        YearMonth month = month(value);
        var view = calculate(month,true);
        return Map.of("month",value,"workers",view.workers(),"lines",view.lines(),"fingerprint",view.fingerprint());
    }

    public List<ReportWorker> rows(String value) {
        return calculate(month(value),false).workers();
    }

    public static BigDecimal total(List<ReportWorker> rows) {
        return rows.stream().map(ReportWorker::earned).reduce(ZERO.setScale(2),BigDecimal::add);
    }

    public Report report(String id) {
        return db.json.read(str(db.one("SELECT report_json FROM payroll_report WHERE id=?",id),"report_json"),Report.class);
    }

    public Report capture(Capture request, Actor actor) {
        if(!actor.admin()) throw new Problem(403,"只有老板可以正式生成工资核对表");
        if(request==null || request.id()==null || !request.id().matches("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}")
            || request.fingerprint()==null || !request.fingerprint().matches("[a-f0-9]{64}")){
            throw new Problem(400,"缺少工资核对表的出表标识或核对依据");
        }
        YearMonth month = month(request.month());
        return db.tx.execute(status -> {
            db.lockMonth(request.month());
            var existing = db.rows("SELECT * FROM payroll_report WHERE id=?",request.id());
            if(!existing.isEmpty()) {
                var row = existing.getFirst();
                if(!actor.id().equals(str(row,"created_by")) || !request.month().equals(str(row,"month_key"))
                    || !request.fingerprint().equals(str(row,"fingerprint"))){
                    throw new Problem(409,"出表标识已用于其他内容");
                }
                return db.json.read(str(row,"report_json"),Report.class);
            }
            var view = calculate(month,false);
            if(view.workers().isEmpty()) throw new Problem(400,"该月没有可出表的采摘工资记录");
            if(!request.fingerprint().equals(view.fingerprint())) {
                throw new Problem(409,"月度账目已变化，请重新核对后出表");
            }
            var history = db.rows("SELECT report_json FROM payroll_report WHERE month_key=? ORDER BY version DESC LIMIT 1",request.month());
            Report previous = history.isEmpty() ? null : db.json.read(str(history.getFirst(),"report_json"),Report.class);
            var previousWork = new HashMap<String,String>();
            if(previous!=null) for(var worker : previous.workers()) previousWork.put(worker.workerId(),worker.workFingerprint());
            var workers = view.workers().stream().map(w -> new ReportWorker(w.workerId(),w.code(),w.name(),
                w.pieces(),w.weightKg(),w.earned(),w.workFingerprint(),
                previous!=null && !w.workFingerprint().equals(previousWork.get(w.workerId())))).toList();
            int version = previous==null ? 1 : previous.version()+1;
            db.jdbc.update("INSERT INTO payroll_report(id,month_key,version,fingerprint,report_json,created_by) VALUES(?,?,?,?,?,?)",
                request.id(),request.month(),version,request.fingerprint(),"{}",actor.id());
            String createdAt = str(db.one("SELECT created_at FROM payroll_report WHERE id=?",request.id()),"created_at");
            var report = new Report(request.id(),request.month(),version,createdAt,actor.name(),workers,total(workers));
            db.jdbc.update("UPDATE payroll_report SET report_json=? WHERE id=?",db.json.write(report),report.id());
            db.jdbc.update("""
                INSERT INTO payroll_report_record (report_id,record_id)
                SELECT ?,id FROM harvest_record WHERE work_date>=? AND work_date<? AND deleted=FALSE
                """,report.id(),month.atDay(1),month.plusMonths(1).atDay(1));
            db.audit(actor,"PAYROLL_REPORT",report.id(),null,
                Map.of("month",report.month(),"version",version,"workers",workers.size(),"total",report.total()),"生成月度工资核对表");
            return report;
        });
    }
}
