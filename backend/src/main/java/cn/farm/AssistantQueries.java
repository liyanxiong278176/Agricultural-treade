package cn.farm;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;

import static cn.farm.Domain.*;
import static cn.farm.Store.*;

@Service
class AssistantQueries {
    static final String TOOL = "query_farm";
    private static final Set<String> FARM_LISTS = Set.of("plot", "lots", "delivery",
            "customer", "receipt", "refund", "credit", "return", "loss", "hold", "issues",
            "review", "accounts");
    private static final Set<String> CATALOG_LISTS = Set.of("workers", "categories", "products", "groups",
            "plots", "baskets", "users");
    private static final List<String> FILTERS = List.of("month", "date", "from", "to", "q", "page", "id",
            "plotId", "productId", "categoryId", "customerId", "workerId", "groupId",
            "recordId", "settlementId", "status", "period", "action", "active", "deleted");
    private static final ToolSpecification SPEC = specification();

    record Source(String page, String label, String scope, String kind, String month, String date,
                  String from, String to, String search) {}
    record Result(Object data, Source source) {}
    private record View(String page, String label, String period, Object data) {}

    private final Store db;
    private final PagedQueries queries;
    private final FarmApi farm;
    private final Catalog catalog;

    AssistantQueries(Store db, PagedQueries queries, FarmApi farm, Catalog catalog) {
        this.db = db;
        this.queries = queries;
        this.farm = farm;
        this.catalog = catalog;
    }

    private static ToolSpecification specification() {
        var schema = JsonObjectSchema.builder()
                .addStringProperty("dataset", "数据集，按问题选择")
                .addStringProperty("kind", "farm、catalog 或 history 的子类")
                .addStringProperty("view", "聚合查询使用 summary，明细查询使用 detail");
        for (String filter : FILTERS) schema.addStringProperty(filter);
        return ToolSpecification.builder().name(TOOL).parameters(schema.required("dataset").build())
                .description("""
                        只读查询田间账本，可多次调用。每页最多 20 条，page 从 1 开始。
                        records 采摘明细、payroll 最新应发工资、plot_costs 地块人工成本，均需 month (YYYY-MM)。
                        daily 每日核对需 date；payroll_report 正式工资表指定 id；print 每日核对打印快照指定 id。
                        farm 可指定 kind: plot 地块、lots 采收去向、delivery 送货、customer 客户、
                        receipt 收款、refund 退款、credit 抵扣、return 退货、loss 损耗、hold 暂停、
                        issues 核对事项、review 核对处理、accounts 当前客户货款。
                        种植、农事、施药、生产费用和完整经营成本管理已移除，不可查询或引导维护。采摘不需要种植批次；新采收来源按地块、产品、实际日期汇总。地块人工成本仅为采摘工资，不是利润。accounts 仅反映当前余额，不能按历史日期查询。
                        trace 采收去向追溯指定 id；catalog 的 kind: workers,categories,products,groups,plots,baskets,users；
                        baskets 是单个空筐的筐重；采摘总量现场填写，净重＝总量－筐重×筐数，不再维护毛重配置。
                        rules 计费规则；history 的 kind: audit,history,prints,settlements,settlement-lines,payroll-reports。
                        history 的单条记录更正需 recordId，结算明细需 settlementId，正式工资版本列表需 month。
                        q 可筛名称或工号，支持日期的筛选使用 YYYY-MM-DD。需要精确筛选时先查询资料取得对应 ID。
                        只问合计、排名时优先使用 view=summary，工资、地块人工成本、已登记成本销售和客户货款支持汇总。
                        只按返回的 summary 汇报全量合计；items 是本页明细。没有 summary 时不得把本页说成全量。
                        """).build();
    }

    List<ToolSpecification> tools() { return List.of(SPEC); }
    Map<String,Object> wireTool() {
        var properties=new LinkedHashMap<String,Object>();
        for(String key : java.util.stream.Stream.concat(java.util.stream.Stream.of("dataset","kind","view"),FILTERS.stream()).toList())
            properties.put(key,Map.of("type","string"));
        return Map.of("type","function","function",Map.of("name",TOOL,"description",SPEC.description(),
                "parameters",Map.of("type","object","properties",properties,"required",List.of("dataset"))));
    }
    void validatePublicSearch(String query) {
        if(query==null || query.isBlank() || query.codePointCount(0,query.length())>128 ||
                query.matches("(?s).*(工资|欠款|密码|令牌|工号|身份证|手机号|客户明细|工人姓名|\\d{7,}).*"))
            throw new Problem(400,"请使用不含内部明细的公开搜索关键词（1 至 128 字）");
        var names=db.rows("SELECT name FROM worker UNION SELECT display_name AS name FROM farm_user");
        for(var row:db.rows("SELECT body_json FROM farm_document WHERE kind='customer'")) {
            var customer=db.json.read(str(row,"body_json"),Map.class);
            if(customer.get("name") instanceof String name)names.add(Map.of("name",name));
        }
        for(var row:names) {
            String name=str(row,"name").strip();
            if(name.length()>=2 && query.toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT)))
                throw new Problem(400,"搜索关键词不能包含内部人员或客户姓名");
        }
    }

    Result run(String tool, String arguments, Actor actor) {
        if (!TOOL.equals(tool)) throw new Problem(400, "未知查询工具");
        if (arguments == null || arguments.length() > 6000) throw new Problem(400, "查询参数无效");
        Map<?,?> input = db.json.read(arguments, Map.class);
        if (input == null) throw new Problem(400, "查询参数无效");
        String dataset = Objects.toString(input.get("dataset"), "");
        String detail = Objects.toString(input.get("view"), "detail");
        if (!Set.of("summary", "detail").contains(detail)) throw new Problem(400, "未知查询视图");
        var options = new LinkedHashMap<String,String>();
        for (String name : FILTERS) {
            Object value = input.get(name);
            if (value == null) continue;
            if (!(value instanceof String text) || text.length() > 100) throw new Problem(400, "查询参数无效：" + name);
            if (!text.isBlank()) options.put(name, text.trim());
        }
        options.put("size", "20");
        queries.positive(options, "page", 1);
        for (String field : List.of("date", "from", "to")) if (options.containsKey(field)) LocalDate.parse(options.get(field));
        if (Set.of("payroll", "plot_costs").contains(dataset)
                && List.of("date", "from", "to").stream().anyMatch(options::containsKey))
            throw new Problem(400, "该统计按自然月查询，请指定月份");
        if (options.containsKey("date") && Set.of("records", "farm").contains(dataset)) {
            options.putIfAbsent("from", options.get("date"));
            options.putIfAbsent("to", options.get("date"));
        }
        if (options.getOrDefault("from", "").compareTo(options.getOrDefault("to", "9999")) > 0)
            throw new Problem(400, "起始日期晚于结束日期");
        String kind = Objects.toString(input.get("kind"), "");
        View view = switch (dataset) {
            case "records" -> new View("records", "采摘账本", "实际采摘日期", queries.records(options));
            case "payroll" -> new View("payroll", "月度工资", "当前有效采摘记录核算的应发工资", queries.wages(options));
            case "payroll_report" -> new View("payroll", "月度工资核对表", "正式出表版本",
                    queries.payroll.report(queries.required(options, "id")));
            case "plot_costs" -> plotCosts(options, actor);
            case "daily" -> new View("daily", "每日核对", "实际采摘日期", queries.day(options, actor));
            case "print" -> new View("daily", "每日核对打印快照", "历史打印版本",
                    queries.prints.compare(queries.required(options, "id"), actor));
            case "trace" -> {
                kind = "lots";
                yield new View("farm", "采收去向", "采收批次追溯", farm.farm.trace(queries.required(options, "id")));
            }
            case "farm" -> farmView(kind, options, actor);
            case "catalog" -> catalogView(kind, options, actor);
            case "rules" -> new View(actor.admin() ? "catalog" : "records", "采摘计费规则", "已发布规则",
                    queries.slice(catalog.rules().stream().filter(row -> queries.matches(row, queries.term(options)))
                            .filter(row -> !options.containsKey("productId") || options.get("productId").equals(str(row, "product_id"))).toList(), options));
            case "history" -> history(kind, options, actor);
            default -> throw new Problem(400, "未知业务查询");
        };
        Object data = view.data();
        if (detail.equals("summary")) {
            if (!(data instanceof Map<?,?> result) || !result.containsKey("summary"))
                throw new Problem(400, "该查询没有汇总口径，请查询所需明细");
            data = Map.of("total", result.get("total"), "summary", result.get("summary"));
        }
        return new Result(data, new Source(view.page(), view.label(), view.period(), kind,
                options.get("month"), options.get("date"), options.get("from"), options.get("to"), options.get("q")));
    }

    private View plotCosts(Map<String,String> options, Actor actor) {
        var rows = queries.costRows(options, actor);
        var byPlot = new LinkedHashMap<String,Map<String,Object>>();
        for (var row : rows) {
            var plot = byPlot.computeIfAbsent(str(row, "plotId"), id -> new LinkedHashMap<>(
                    Map.of("plot", row.get("plot"), "plotId", id, "amount", BigDecimal.ZERO)));
            plot.put("amount", amount(plot, "amount").add(amount(row, "amount")));
        }
        var ranking = byPlot.values().stream()
                .sorted(Comparator.comparing((Map<String,Object> row) -> amount(row, "amount")).reversed()).toList();
        var result = new LinkedHashMap<>(queries.slice(rows, options));
        result.put("summary", Map.of("amount", sum(rows, "amount"), "topPlots", ranking.stream().limit(20).toList()));
        return new View("plots", "地块人工成本", "按实际采摘月份分摊的采摘工资", result);
    }

    private View farmView(String kind, Map<String,String> options, Actor actor) {
        if (!FARM_LISTS.contains(kind)) throw new Problem(400, "未知销售经营资料");
        if (kind.equals("accounts") && (options.containsKey("from") || options.containsKey("to")))
            throw new Problem(400, "客户货款是当前余额，历史收退款请查询对应单据");
        var rows = farm.filtered(kind, options, actor);
        var result = new LinkedHashMap<>(queries.slice(rows, options));
        String scope = switch (kind) {
            case "accounts" -> {
                result.put("summary", Map.of("unpaid", sum(rows, "unpaid"), "over", sum(rows, "over")));
                yield "当前客户货款余额";
            }
            default -> "销售经营业务记录";
        };
        String label = switch (kind) {
            case "accounts", "receipt", "refund", "credit" -> "客户货款";
            case "delivery", "return" -> "送货销售";
            case "plot" -> "地块资料";
            case "lots", "loss", "hold" -> "采收去向";
            case "customer" -> "客户资料";
            default -> "核对中心";
        };
        return new View("farm", label, scope, result);
    }

    private View catalogView(String kind, Map<String,String> options, Actor actor) {
        if (!CATALOG_LISTS.contains(kind)) throw new Problem(400, "未知基础资料");
        if (!actor.admin() && Set.of("workers", "categories", "products", "groups", "plots").contains(kind)) {
            // The recorder already receives this reference data from the authenticated ledger bootstrap.
            String table = switch (kind) {
                case "workers" -> "worker";
                case "categories" -> "category";
                case "products" -> "product";
                case "groups" -> "farm_group";
                default -> "farm_plot";
            };
            return new View("records", "采摘参考资料", "当前账本参考资料",
                    queries.slice(db.rows("SELECT * FROM " + table + " ORDER BY name,id").stream()
                            .filter(row -> queries.matches(row, queries.term(options))).toList(), options));
        }
        return new View("catalog", "基础资料", "当前资料",
                queries.catalog(kind, options, actor));
    }

    private View history(String kind, Map<String,String> options, Actor actor) {
        String page = switch (kind) {
            case "audit" -> "audit";
            case "history" -> "records";
            case "prints" -> "daily";
            case "settlements", "settlement-lines", "payroll-reports" -> "payroll";
            default -> throw new Problem(400, "未知历史资料");
        };
        String label = switch (page) {
            case "audit" -> "操作日志";
            case "records" -> "采摘更正历史";
            case "daily" -> "打印快照";
            default -> "工资历史版本";
        };
        var data = new LinkedHashMap<>(queries.history(kind, options, actor));
        if (kind.equals("audit") || kind.equals("history")) {
            @SuppressWarnings("unchecked") var rows = (List<Map<String,Object>>) data.get("items");
            data.put("items", rows.stream().map(row -> {
                var copy = new LinkedHashMap<>(row);
                for (String key : List.of("before_json", "after_json")) {
                    if (row.get(key) != null) copy.put(key, db.json.write(removeCredentials(db.json.read(str(row, key), Object.class))));
                }
                return copy;
            }).toList());
        }
        return new View(page, label, "系统已保留的历史记录", data);
    }

    private Object removeCredentials(Object data) {
        if (data instanceof List<?> list) return list.stream().map(this::removeCredentials).toList();
        if (!(data instanceof Map<?,?> map)) return data;
        var result = new LinkedHashMap<String,Object>();
        map.forEach((key, value) -> {
            String name = key.toString().replaceAll("[_\\-]", "").toLowerCase(Locale.ROOT);
            if (!Set.of("password", "passwordhash", "token", "tokenhash", "apikey", "secret", "authorization",
                    "sessiontoken", "dbpassword").contains(name)) result.put(key.toString(), removeCredentials(value));
        });
        return result;
    }

    private BigDecimal amount(Map<String,Object> row, String field) {
        Object value = row.get(field);
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }

    private BigDecimal sum(List<Map<String,Object>> rows, String field) {
        return rows.stream().map(row -> amount(row, field)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
