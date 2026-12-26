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

    public record ReportWorker(String workerId, String code, String name, BigDecimal pieces,
                               BigDecimal weightKg, BigDecimal earned) {}
    private record View(List<Map<String,Object>> lines, List<ReportWorker> workers) {}
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private static class WorkerTotal {
        final String id;
        final String code;
        final String name;
        BigDecimal pieces = ZERO;
        BigDecimal weightKg = ZERO;
        BigDecimal earned = ZERO.setScale(2);

        WorkerTotal(Map<String,Object> row) {
            id = str(row,"worker_id");
            code = str(row,"worker_code");
            name = str(row,"worker_name");
        }

        void add(BigDecimal baskets, BigDecimal kg, BigDecimal amount) {
            pieces = pieces.add(baskets);
            weightKg = weightKg.add(kg);
            earned = earned.add(amount);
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
            totals.computeIfAbsent(str(row,"worker_id"), key -> new WorkerTotal(row)).add(pieces,weightKg,quote.amount());
            if(includeLines) lines.add(Map.of("record",row,"amount",quote.amount()));
        }
        var workers = totals.values().stream()
            .sorted(Comparator.comparing((WorkerTotal w) -> w.code).thenComparing(w -> w.id))
            .map(w -> new ReportWorker(w.id,w.code,w.name,w.pieces,w.weightKg,w.earned))
            .toList();
        return new View(lines,workers);
    }

    public Map<String,Object> details(String value) {
        YearMonth month = month(value);
        var view = calculate(month,true);
        return Map.of("month",value,"workers",view.workers(),"lines",view.lines());
    }

    public List<ReportWorker> rows(String value) {
        return calculate(month(value),false).workers();
    }

    public static BigDecimal total(List<ReportWorker> rows) {
        return rows.stream().map(ReportWorker::earned).reduce(ZERO.setScale(2),BigDecimal::add);
    }

}
