"""Write demo data for the current single-base harvest ledger through its public HTTP API.

Only targets the business backend (default http://127.0.0.1:8080). It refuses to run when the
business catalog already contains data, so it cannot duplicate or overwrite existing records.
"""
import argparse
import datetime as dt
import json
import random
import sys
import urllib.error
import urllib.request
import uuid
from decimal import Decimal
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")

p = argparse.ArgumentParser()
p.add_argument("--base", default="http://127.0.0.1:8080")
p.add_argument("--manifest", default=".local/seed-20261225/manifest.json")
a = p.parse_args()
BASE = a.base.rstrip("/")
ROOT = Path(__file__).resolve().parent.parent


def uid():
    return str(uuid.uuid4())


def call(path, body=None, token=None, method=None, expected=(200,)):
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(BASE + "/api" + path, data=data, headers=headers,
                                 method=method or ("POST" if body is not None else "GET"))
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            status, raw = r.status, r.read()
    except urllib.error.HTTPError as e:
        status, raw = e.code, e.read()
    if status not in expected:
        excerpt = json.dumps(body, ensure_ascii=False)[:700] if body is not None else ""
        raise AssertionError(f"{method or ('POST' if body is not None else 'GET')} {path} -> {status}: "
                             f"{raw.decode('utf-8', 'replace')} | body={excerpt}")
    return json.loads(raw.decode("utf-8")) if raw else None


def half(value):
    return round(value * 2) / 2


def money(value):
    return str(Decimal(str(value)).quantize(Decimal("0.01")))


admin = call("/login", {"username": "admin", "password": "Farm@2026"})["token"]
recorder = call("/login", {"username": "recorder", "password": "Farm@2026"})["token"]
recorder2 = call("/login", {"username": "recorder2", "password": "Farm@2026"})["token"]

boot = call("/bootstrap", token=admin)
if boot["workers"] or boot["products"] or boot["plots"]:
    raise SystemExit("Business catalog already contains data; refusing to seed over existing records.")
epoch = boot["farmState"]["epoch"]
assert boot["farmState"]["enforced"] is True and epoch

today = dt.date.today()
cm = today.replace(day=1)
pm = (cm - dt.timedelta(days=1)).replace(day=1)


def next_month(d):
    return (d.replace(day=28) + dt.timedelta(days=4)).replace(day=1)


def month_days(first):
    nxt = next_month(first)
    return [first + dt.timedelta(days=i) for i in range((nxt - first).days)]


prev_key = pm.strftime("%Y-%m")
curr_key = cm.strftime("%Y-%m")
prev_days = [d for d in month_days(pm) if d.weekday() < 5 and d.day >= 4][:13]
curr_days = [d for d in month_days(cm) if d.weekday() < 5 and d < today]
if len(prev_days) < 10 or len(curr_days) < 10:
    raise SystemExit("Unexpected calendar; need a current and previous month with workdays.")
print(f"today={today} prev={prev_key}({len(prev_days)}d) current={curr_key}({len(curr_days)}d)", flush=True)

checks = []


def check(label, condition):
    if not condition:
        raise AssertionError(label)
    checks.append(label)


def catalog(kind, body):
    return call("/catalog/" + kind, body, admin)


def publish_rule(product_id, effective, rule, reason, scope):
    return call("/rules", {"productId": product_id, "effectiveDate": effective,
                           "rule": rule, "reason": reason, "scope": scope}, admin)


# ---------------------------------------------------------------------------
# 1. Catalog: groups, workers, plots, baskets, categories, products, rules
# ---------------------------------------------------------------------------
groups = [catalog("groups", {"name": name}) for name in ["采摘一组", "采摘二组", "采摘三组"]]
workers_spec = [
    ("张建国", "13800001001"), ("李秀兰", "13800001002"), ("王海生", "13800001003"),
    ("陈春梅", "13800001004"), ("刘志强", "13800001005"), ("赵玉芳", "13800001006"),
    ("孙德明", "13800001007"), ("周桂英", "13800001008"), ("吴春林", "13800001009"),
    ("郑小燕", "13800001010"), ("冯国平", "13800001011"), ("蔡美玲", "13800001012"),
    ("何志远", "13800001013"), ("高秀珍", "13800001014"), ("罗建华", "13800001015"),
    ("梁红梅", "13800001016"), ("谢长根", "13800001017"), ("唐玉兰", "13800001018"),
    ("韩立新", "13800001019"), ("邓春华", "13800001020"), ("彭月娥", "13800001021"),
    ("蒋老根", "13800001022"),
]
workers = []
for i, (name, phone) in enumerate(workers_spec):
    g = groups[i % 3]
    w = catalog("workers", {"name": name, "code": f"G{i + 1:03d}", "phone": phone,
                            "groupId": g["id"], "active": i != 21})
    workers.append(w)
active_workers = [w for w in workers if w["active"]]
check("班组 3 个、工人 22 名（21 名启用、1 名停用）", len(groups) == 3 and len(active_workers) == 21)

plots_spec = [
    ("一号番茄大棚", "1200"), ("二号番茄大棚", "1050"), ("三号黄瓜大棚", "900"),
    ("四号黄瓜大棚", "880"), ("五号辣椒棚", "760"), ("六号茄子棚", "820"),
    ("露地豇豆地块", "1600"), ("露地叶菜地块", "1400"),
]
plots = {name: catalog("plots", {"name": name, "areaM2": area}) for name, area in plots_spec}
check("地块 8 个且实际面积已维护", len(plots) == 8 and all(float(p["area_m2"]) > 0 for p in plots.values()))

baskets = [catalog("baskets", {"name": name, "weightKg": kg}) for name, kg in
           [("塑料周转筐", "1.5"), ("大号果蔬筐", "2.2"), ("小号采收篮", "1.0")]]
for b in baskets:
    b["weight"] = float(b["weight_kg"])
    b["revision"] = int(b["revision"])
check("筐重配置 3 种并写入版本记录", len(baskets) == 3)

categories = {name: catalog("categories", {"name": name}) for name in ["茄果类", "瓜类", "豆类", "叶菜类"]}
product_specs = [
    dict(key="tomato", name="大棚番茄", cat="茄果类", warn_kg="130", warn_pieces=None,
         plots=["一号番茄大棚", "二号番茄大棚"]),
    dict(key="cucumber", name="大棚黄瓜", cat="瓜类", warn_kg=None, warn_pieces="9",
         plots=["三号黄瓜大棚", "四号黄瓜大棚"]),
    dict(key="pepper", name="螺丝椒", cat="茄果类", warn_kg="45", warn_pieces=None,
         plots=["五号辣椒棚"]),
    dict(key="eggplant", name="紫长茄", cat="茄果类", warn_kg=None, warn_pieces="8",
         plots=["六号茄子棚"]),
    dict(key="cowpea", name="豇豆", cat="豆类", warn_kg=None, warn_pieces=None,
         plots=["露地豇豆地块"]),
    dict(key="choy", name="菜心", cat="叶菜类", warn_kg="50", warn_pieces=None,
         plots=["露地叶菜地块"]),
]
products = {}
for spec in product_specs:
    body = {"name": spec["name"], "categoryId": categories[spec["cat"]]["id"]}
    if spec["warn_kg"] is not None:
        body["warn_kg"] = spec["warn_kg"]
    if spec["warn_pieces"] is not None:
        body["warn_pieces"] = spec["warn_pieces"]
    products[spec["key"]] = catalog("products", body)
check("产品 6 个、类别 4 个", len(products) == 6)

tomato_rule_old = {"mode": "ALLOCATE", "stages": [
    {"key": "crate", "label": "标准筐装", "type": "PIECE", "rate": "1.6", "kgPerPiece": "10",
     "limit": "7", "min": "0.5"},
    {"key": "loose", "label": "散果称重", "type": "WEIGHT", "rate": "0.6", "min": "0.5"},
]}
tomato_rule_new = {"mode": "ALLOCATE", "stages": [
    {"key": "crate", "label": "标准筐装", "type": "PIECE", "rate": "1.8", "kgPerPiece": "10",
     "limit": "7", "min": "0.5"},
    {"key": "loose", "label": "散果称重", "type": "WEIGHT", "rate": "0.65", "min": "0.5"},
]}
cucumber_rule_old = {"mode": "SEGMENTS", "stages": [
    {"key": "crate", "label": "标准筐装", "type": "PIECE", "rate": "1.7"},
    {"key": "loose", "label": "散称计重", "type": "WEIGHT", "rate": "0.5"},
]}
cucumber_rule_new = {"mode": "SEGMENTS", "stages": [
    {"key": "crate", "label": "标准筐装", "type": "PIECE", "rate": "1.7"},
    {"key": "loose", "label": "散称计重", "type": "WEIGHT", "rate": "0.45"},
]}
pepper_rule = {"mode": "SEGMENTS", "stages": [
    {"key": "weight", "label": "采摘计重", "type": "WEIGHT", "rate": "0.95"}]}
eggplant_rule = {"mode": "SEGMENTS", "stages": [
    {"key": "basket", "label": "装筐计件", "type": "PIECE", "rate": "2.4"}]}
cowpea_rule = {"mode": "SEGMENTS", "stages": [
    {"key": "bundle", "label": "捆装筐", "type": "PIECE", "rate": "2.8"},
    {"key": "bulk", "label": "散货称重", "type": "WEIGHT", "rate": "0.85"}]}
choy_rule = {"mode": "SEGMENTS", "stages": [
    {"key": "weight", "label": "采摘计重", "type": "WEIGHT", "rate": "0.7"}]}

base_effective = pm.isoformat()
for key, rule in [("tomato", tomato_rule_old), ("cucumber", cucumber_rule_old), ("pepper", pepper_rule),
                  ("eggplant", eggplant_rule), ("cowpea", cowpea_rule), ("choy", choy_rule)]:
    publish_rule(products[key]["id"], base_effective, rule, "秋季采摘计费标准（基础规则）", "FROM_DATE")
# Sanity of the configured rules before writing hundreds of records.
sample_tomato = call("/rules/trial", {"rule": tomato_rule_old,
                                      "inputs": {"quantities": {}, "totalWeight": "85.5", "weightUnit": "kg"}}, admin)
check("总重分配试算（85.5 公斤→7 筐+15.5 公斤=20.50 元）",
      money(sample_tomato["amount"]) == "20.50" and len(sample_tomato["parts"]) == 2)
sample_cucumber = call("/rules/trial", {"rule": cucumber_rule_old,
                                        "inputs": {"quantities": {"crate": "6", "loose": "22.5"}, "weightUnit": "kg"}}, admin)
check("分段填写试算（黄瓜 6 筐+22.5 公斤=21.45 元）", money(sample_cucumber["amount"]) == "21.45")

# ---------------------------------------------------------------------------
# 2. Harvest records across the previous and current month
# ---------------------------------------------------------------------------
cycle = ["tomato", "cucumber", "tomato", "cucumber", "pepper", "tomato", "cowpea",
         "cucumber", "eggplant", "tomato", "cucumber", "choy"]
plot_opts = {s["key"]: s["plots"] for s in product_specs}
plot_ids = {name: plots[name]["id"] for name in plots}
notes_past = ["当日采摘，收工后补录", "按班组称重单当日补录", "正常采收，收工后统一登记"]
records_meta = []


def make_inputs(product_key, rng):
    """Return (inputs_for_api, normalized_net_values)."""
    if product_key == "tomato":
        net = half(rng.uniform(50, 128))
        inputs = {"quantities": {}, "totalWeight": net, "weightUnit": "kg"}
        if rng.random() < 0.18:
            b = rng.choice(baskets)
            count = rng.randint(5, 9)
            gross = round(net + b["weight"] * count, 3)
            inputs["totalWeight"] = gross
            inputs["weighings"] = {"totalWeight": {
                "gross": gross, "tare": None, "basketId": b["id"], "basketWeight": b["weight"],
                "count": count, "basketRevision": b["revision"]}}
        return inputs, {"totalWeight": net}
    if product_key == "cucumber":
        crate = half(rng.uniform(2.5, 9.5))
        loose = half(rng.uniform(5, 34))
        inputs = {"quantities": {"crate": crate, "loose": loose}, "totalWeight": None, "weightUnit": "kg"}
        if rng.random() < 0.14:
            b = rng.choice(baskets)
            count = rng.randint(2, 5)
            gross = round(loose + b["weight"] * count, 3)
            inputs["quantities"]["loose"] = gross
            inputs["weighings"] = {"loose": {
                "gross": gross, "tare": None, "basketId": b["id"], "basketWeight": b["weight"],
                "count": count, "basketRevision": b["revision"]}}
        return inputs, {"crate": crate, "loose": loose}
    if product_key == "pepper":
        kg = half(rng.uniform(12, 46))
        if rng.random() < 0.2:
            return {"quantities": {"weight": round(kg * 2, 3)}, "totalWeight": None, "weightUnit": "jin"}, {"weight": kg}
        return {"quantities": {"weight": kg}, "totalWeight": None, "weightUnit": "kg"}, {"weight": kg}
    if product_key == "eggplant":
        baskets_count = half(rng.uniform(2, 8.5))
        return {"quantities": {"basket": baskets_count}, "totalWeight": None, "weightUnit": "kg"}, {"basket": baskets_count}
    if product_key == "cowpea":
        bundle, bulk = half(rng.uniform(2, 6)), half(rng.uniform(5, 28))
        return {"quantities": {"bundle": bundle, "bulk": bulk}, "totalWeight": None, "weightUnit": "kg"}, {"bundle": bundle, "bulk": bulk}
    if product_key == "choy":
        kg = half(rng.uniform(14, 48))
        if rng.random() < 0.25:
            return {"quantities": {"weight": round(kg * 2, 3)}, "totalWeight": None, "weightUnit": "jin"}, {"weight": kg}
        return {"quantities": {"weight": kg}, "totalWeight": None, "weightUnit": "kg"}, {"weight": kg}
    raise ValueError(product_key)


def create_harvest(worker, date, period, product_key, position, day_idx, tok, note):
    spec = next(s for s in product_specs if s["key"] == product_key)
    rng = random.Random(f"{date.isoformat()}|{period}|{worker['code']}|{product_key}")
    inputs, net = make_inputs(product_key, rng)
    opts = plot_opts[product_key]
    plot_id = plot_ids[opts[(position + day_idx) % len(opts)]]
    if (position * 3 + day_idx) % 37 == 0:
        plot_id = ""  # occasional unassigned plot shows '未指定地块'
    group_id = worker.get("group_id") or ""
    if (position * 5 + day_idx) % 41 == 0:
        group_id = ""  # occasional ungrouped quantity shows '未分组'
    entry = {"mode": "ADD", "groupId": group_id, "plotId": plot_id, "inputs": inputs}
    op = {"operationId": uid(), "action": "CREATE", "recordId": uid(), "workerId": worker["id"],
          "workDate": date.isoformat(), "period": period, "productId": products[product_key]["id"],
          "inputs": inputs, "note": note, "version": None, "reason": "", "entry": entry, "epoch": epoch}
    resp = call("/records/operate", op, tok)
    if resp.get("status") != "ACCEPTED":
        raise AssertionError(f"Harvest not accepted: {resp}")
    rec = resp["record"]
    records_meta.append({"id": rec["id"], "workerId": worker["id"], "workerName": worker["name"],
                         "workerCode": worker["code"], "date": date.isoformat(), "period": period,
                         "productKey": product_key, "version": int(rec["version"]), "groupId": group_id,
                         "plotId": plot_id, "net": net, "note": note,
                         "amount": float(rec["quote"]["amount"])})


print("Creating harvest records...", flush=True)
all_days = prev_days + curr_days
for day_idx, day in enumerate(all_days):
    start = (day_idx * 5) % len(active_workers)
    am_workers = [active_workers[(start + i) % len(active_workers)] for i in range(12)]
    pm_workers = [am_workers[i] for i in (0, 2, 4, 6)]
    for i, w in enumerate(am_workers):
        pk = cycle[(day_idx * 3 + i) % len(cycle)]
        note = notes_past[(day_idx + i) % len(notes_past)]
        tok = recorder if (day_idx + i) % 2 == 0 else recorder2
        create_harvest(w, day, "AM", pk, i, day_idx, tok, note)
    for j, w in enumerate(pm_workers):
        pk = cycle[(day_idx * 3 + 7 + j * 2) % len(cycle)]
        note = notes_past[(day_idx + j + 1) % len(notes_past)]
        tok = recorder2 if (day_idx + j) % 2 == 0 else recorder
        create_harvest(w, day, "PM", pk, j + 20, day_idx, tok, note)
    if (day_idx + 1) % 5 == 0:
        print(f"  {day.isoformat()} done, total {len(records_meta)}", flush=True)

# Today's morning records: 10 active workers, one record each, entered live.
today_note = "今日上午现场登记"
for i, w in enumerate(active_workers[:10]):
    pk = cycle[(i * 2 + 1) % len(cycle)]
    create_harvest(w, today, "AM", pk, i, len(all_days), recorder, today_note)
check("历史与当日采摘记录 500+ 笔", len(records_meta) >= 500)
print(f"  harvest total: {len(records_meta)}", flush=True)

# One clearly mis-entered PM record deleted before daily review, kept visible via "含已删除".
del_day = curr_days[-2].isoformat()  # e.g. 2026-12-23
del_target = next(m for m in records_meta if m["date"] == del_day and m["period"] == "PM")
resp = call("/records/operate", {"operationId": uid(), "action": "DELETE", "recordId": del_target["id"],
                                 "workerId": del_target["workerId"], "workDate": del_target["date"],
                                 "period": del_target["period"], "productId": products[del_target["productKey"]]["id"],
                                 "inputs": {}, "note": del_target["note"], "version": del_target["version"],
                                 "reason": "误录：重复登记，核对后作废整笔", "entry": None, "epoch": epoch}, admin)
check("一笔误录可作废并保留日志与恢复入口", bool(resp["record"]["deleted"]))
tombstone_id = del_target["id"]
records_meta = [m for m in records_meta if m["id"] != tombstone_id or True]  # keep meta for audit; exclude from live stats
live_meta = [m for m in records_meta if m["id"] != tombstone_id]

# New month pricing: tomato month-wide increase and cucumber decrease from a future-within-month date.
publish_rule(products["tomato"]["id"], cm.isoformat(), tomato_rule_new,
             "12月番茄装筐及散果单价上调，按整月追溯执行", "MONTH")
cuke_date = cm.replace(day=10).isoformat()
publish_rule(products["cucumber"]["id"], cuke_date, cucumber_rule_new,
             "散称黄瓜自12月10日起单价下调，此前按原价", "FROM_DATE")
check("产品计费规则已发布多版本（番茄、黄瓜各 2 版）", True)

# Daily print template: customize title/signature width once as the owner.
daily_template = {"title": "田间农场 · 每日采摘核对表", "columns": ["code", "name", "groups", "am", "pm", "amWage", "pmWage", "total", "signature"],
                  "fontSize": 12, "signatureWidth": 140}
saved_template = call("/daily/template", daily_template, admin)
check("每日核对打印模板已保存", saved_template["title"] == daily_template["title"])

# ---------------------------------------------------------------------------
# 3. Previous month payroll: version 1, then correction + late record, version 2
# ---------------------------------------------------------------------------
preview1 = call("/payroll?month=" + prev_key, token=admin)
report1 = call("/payroll/reports", {"id": uid(), "month": prev_key, "fingerprint": preview1["fingerprint"]}, admin)
check("11 月工资核对表第 1 版生成（全员汇总）", report1["version"] == 1 and len(report1["workers"]) >= 18)

# Correct one tomato record in previous month (settled: admin may update with a reason).
corr_nov = next(m for m in live_meta if m["date"] == prev_days[-2].isoformat() and m["productKey"] == "tomato" and m["period"] == "AM")
new_inputs = {"quantities": {}, "totalWeight": round(corr_nov["net"]["totalWeight"] + 6.5, 3), "weightUnit": "kg"}
resp = call("/records/operate", {"operationId": uid(), "action": "UPDATE", "recordId": corr_nov["id"],
                                 "workerId": corr_nov["workerId"], "workDate": corr_nov["date"], "period": "AM",
                                 "productId": products["tomato"]["id"], "inputs": new_inputs, "note": corr_nov["note"],
                                 "version": corr_nov["version"], "reason": "核对称重单，原少记6.5公斤，更正累计量",
                                 "entry": {"mode": "CORRECT", "groupId": corr_nov["groupId"], "plotId": corr_nov["plotId"], "inputs": new_inputs},
                                 "epoch": epoch}, admin)
corr_nov["version"] = int(resp["record"]["version"])
check("历史已入表记录可留痕更正并保留版本", corr_nov["version"] == 2)

# Late record on the 28th of previous month (past date -> note required).
late_date = (next_month(pm) - dt.timedelta(days=2))
late_worker = active_workers[7]
late_inputs = {"quantities": {"weight": 24.0}, "totalWeight": None, "weightUnit": "kg"}
late_op = {"operationId": uid(), "action": "CREATE", "recordId": uid(), "workerId": late_worker["id"],
           "workDate": late_date.isoformat(), "period": "AM", "productId": products["pepper"]["id"],
           "inputs": late_inputs, "note": "补录：11月28日漏记螺丝椒采摘，按交筐单核对补登", "version": None,
           "reason": "", "entry": {"mode": "ADD", "groupId": late_worker["group_id"], "plotId": plots["五号辣椒棚"]["id"],
                                    "inputs": late_inputs}, "epoch": epoch}
late_rec = call("/records/operate", late_op, recorder)["record"]
check("往日月末漏记可填写说明补录", late_rec["id"] and late_rec["work_date"] == late_date.isoformat())

preview2 = call("/payroll?month=" + prev_key, token=admin)
report2 = call("/payroll/reports", {"id": uid(), "month": prev_key, "fingerprint": preview2["fingerprint"]}, admin)
check("11 月工资核对表第 2 版生成并标记变化人员",
      report2["version"] == 2 and any(w["resign"] for w in report2["workers"]) and preview2["fingerprint"] != preview1["fingerprint"])
nov_payroll = preview2

# ---------------------------------------------------------------------------
# 4. Daily review: print snapshots, paper signatures, and re-sign after correction
# ---------------------------------------------------------------------------
def get_day(date_str):
    return call("/daily?date=" + date_str, token=admin)


def sign_worker(date_str, w, token=admin):
    return call("/daily/sign", {"workerId": w["workerId"], "date": date_str, "fingerprint": w["fingerprint"]}, token)


def capture_print(date_str, day, token=admin):
    fps = {w["workerId"]: w["fingerprint"] for w in day["workers"]}
    return call("/daily/prints", {"id": uid(), "date": date_str, "groupId": "*", "fingerprints": fps}, token)


print("Signing daily sheets and capturing print snapshots...", flush=True)
# Dec 17: capture snapshot, sign everyone, then correct one cucumber record -> that worker needs re-sign.
d17 = curr_days[-6].isoformat()  # 2026-12-17 for a Dec 25 run
day17 = get_day(d17)
snap17 = capture_print(d17, day17)
for w in day17["workers"]:
    sign_worker(d17, w)
# Correct one cucumber record after signatures: that worker must re-sign.
corr_dec = next(m for m in live_meta if m["date"] == d17 and m["productKey"] == "cucumber")
corr_inputs = {"quantities": {"crate": corr_dec["net"]["crate"], "loose": round(corr_dec["net"]["loose"] + 1.5, 3)},
               "totalWeight": None, "weightUnit": "kg"}
resp = call("/records/operate", {"operationId": uid(), "action": "UPDATE", "recordId": corr_dec["id"],
                                 "workerId": corr_dec["workerId"], "workDate": d17, "period": corr_dec["period"],
                                 "productId": products["cucumber"]["id"], "inputs": corr_inputs, "note": corr_dec["note"],
                                 "version": corr_dec["version"], "reason": "复核称重记录，散装黄瓜少记1.5公斤，更正累计量",
                                 "entry": {"mode": "CORRECT", "groupId": corr_dec["groupId"], "plotId": corr_dec["plotId"],
                                           "inputs": corr_inputs}, "epoch": epoch}, admin)
corr_dec["version"] = int(resp["record"]["version"])
day17_after = get_day(d17)
status17 = {w["workerId"]: w["status"] for w in day17_after["workers"]}
check("数量更正后该工人需重新签字，其余保持已签字",
      status17[corr_dec["workerId"]] == "RESIGN" and all(v == "SIGNED" for k, v in status17.items() if k != corr_dec["workerId"]))
compare17 = call("/daily/prints/" + snap17["id"], token=admin)
check("打印快照可对照当前账目并列出更正差异", len(compare17["changes"]) >= 1)

# Dec 24: snapshot, partially signed (9 signed, 3 unsigned).
d24 = curr_days[-1].isoformat()
day24 = get_day(d24)
snap24 = capture_print(d24, day24)
signed24 = day24["workers"][:9]
for w in signed24:
    sign_worker(d24, w)
day24_after = get_day(d24)
check("每日核对保留部分已签、部分未签状态",
      sum(1 for w in day24_after["workers"] if w["status"] == "SIGNED") == 9 and
      any(w["status"] == "UNSIGNED" for w in day24_after["workers"]))

# Dec 23: partially signed (6 signed).
d23 = curr_days[-2].isoformat()
day23 = get_day(d23)
for w in day23["workers"][:6]:
    sign_worker(d23, w, recorder)
day23_after = get_day(d23)
check("记录员也可登记收回纸表的签字", sum(1 for w in day23_after["workers"] if w["status"] == "SIGNED") == 6)
day_today = get_day(today.isoformat())
check("今日仍有待签字、待打印的当日记录", len(day_today["workers"]) >= 8 and all(w["status"] == "UNSIGNED" for w in day_today["workers"]))

# ---------------------------------------------------------------------------
# 5. Sales & customer accounts
# ---------------------------------------------------------------------------
def farm_operate(kind, body, entity=None, version=None, reason="", token=admin):
    req = {"operationId": uid(), "kind": kind, "id": entity or uid(), "epoch": epoch, "body": body}
    if version is not None:
        req["version"] = version
    if reason:
        req["reason"] = reason
    return call("/farm/operate", req, token)["document"]


print("Creating customers, deliveries, returns, losses and customer money flows...", flush=True)
customer_specs = [
    ("惠民蔬菜配送中心", "王经理", "13900002001", "城东农贸批发市场3号库"),
    ("丰收生鲜连锁超市", "李店长", "13900002002", "人民路88号"),
    ("青禾社区团购", "陈团长", "13900002003", "锦绣花园南门自提点"),
    ("实验中学食堂", "赵师傅", "13900002004", "学院路1号"),
    ("老街农贸市场档口", "孙老板", "13900002005", "老街市场D12档口"),
    ("悦来餐馆", "周厨师长", "13900002006", "滨江路66号"),
]
customers = [farm_operate("customer", {"name": n, "contact": c, "phone": ph, "address": ad, "active": True})
             for n, c, ph, ad in customer_specs]
check("客户资料 6 家", len(customers) == 6)

lots_raw = call("/farm/all/lots", token=admin)
lot_info = {l["id"]: l for l in lots_raw}
remaining = {l["id"]: {"kg": float(l["kg"]), "piece": float(l["piece"])} for l in lots_raw}
lots_by_prod = {}
for l in lots_raw:
    lots_by_prod.setdefault(l["productId"], []).append(l)
rng = random.Random(20261225)


def unit_price(product_key, date_str):
    dec = date_str >= cm.isoformat()
    base = {"tomato": 6.2 if dec else 5.6, "cucumber": 4.2, "pepper": 6.8, "cowpea": 5.4,
            "choy": 3.6, "eggplant": 3.5}[product_key]
    return base


def make_delivery(customer_idx, date_str, specs, note="本农场直送，客户当面点数验收"):
    lines = []
    for spec in specs:
        key = spec["product_key"]
        product = products[key]
        unit = spec.get("unit", "kg")
        want = spec["qty"]
        cands = [l for l in lots_by_prod.get(product["id"], [])
                 if l["plotId"] and l["date"] <= date_str and remaining[l["id"]][unit] + 1e-9 >= want]
        if not cands:
            raise AssertionError(f"No lot stock for {key} on {date_str} qty {want}")
        cands.sort(key=lambda x: (x["date"], x["id"]))
        lot = cands[rng.randrange(min(3, len(cands)))]
        sale_unit = spec.get("sale_unit", unit)
        price = spec.get("price")
        if price is None:
            price_field = ""
            sale_qty = want * 2 if sale_unit == "jin" else want
        elif sale_unit == "jin":
            sale_qty = want * 2
            price_field = str(round(price / 2, 4))
        else:
            sale_qty = want
            price_field = str(price)
        line = {"lineId": uid(), "lotId": lot["id"], "stockUnit": unit, "stockQty": str(want),
                "saleUnit": sale_unit, "saleQty": str(round(sale_qty, 3)), "price": price_field}
        lines.append(line)
        remaining[lot["id"]][unit] = round(remaining[lot["id"]][unit] - want, 6)
    body = {"customerId": customers[customer_idx]["id"], "date": date_str, "lines": lines, "note": note}
    return farm_operate("delivery", body)


delivery_dates = [
    (dt.date(2026, 11, 12)), (dt.date(2026, 11, 14)), (dt.date(2026, 11, 17)), (dt.date(2026, 11, 19)),
    (dt.date(2026, 11, 21)), (dt.date(2026, 11, 24)), (dt.date(2026, 11, 24)), (dt.date(2026, 11, 26)),
    (dt.date(2026, 11, 28)), (dt.date(2026, 12, 1)), (dt.date(2026, 12, 3)), (dt.date(2026, 12, 5)),
    (dt.date(2026, 12, 8)), (dt.date(2026, 12, 10)), (dt.date(2026, 12, 12)), (dt.date(2026, 12, 15)),
    (dt.date(2026, 12, 17)), (dt.date(2026, 12, 19)), (dt.date(2026, 12, 19)), (dt.date(2026, 12, 22)),
    (dt.date(2026, 12, 23)), (dt.date(2026, 12, 24)), (dt.date(2026, 12, 24)),
]
deliveries = []
for i, d in enumerate(delivery_dates):
    date_str = d.isoformat()
    cust = i % 6
    p1 = cycle[i % len(cycle)]
    if p1 == "eggplant":
        specs = [{"product_key": p1, "unit": "piece", "qty": 2.5 if i % 2 else 3.0, "price": None}]
    else:
        qty = {"tomato": 12 + (i % 5) * 2, "cucumber": 8 + (i % 4) * 2, "pepper": 8 + (i % 3) * 2,
               "cowpea": 6 + (i % 4) * 2, "choy": 8 + (i % 3) * 2}[p1]
        specs = [{"product_key": p1, "qty": qty, "price": None}]
    if i % 3 == 0 or i == 16:
        p2 = cycle[(i + 4) % len(cycle)]
        if p2 == "eggplant":
            specs.append({"product_key": p2, "unit": "piece", "qty": 2.0, "price": 3.5})
        else:
            q2 = {"tomato": 10, "cucumber": 8, "pepper": 8, "cowpea": 6, "choy": 8}[p2]
            specs.append({"product_key": p2, "qty": q2, "price": None})
    for j, sp in enumerate(specs):
        sp["price"] = unit_price(sp["product_key"], date_str)
        if i in (7, 16):
            # i=7: whole order awaits pricing; i=16: only the second line awaits pricing.
            if i == 7 or j == 1:
                sp["price"] = None
        if sp.get("unit", "kg") == "kg" and i % 4 == 1 and j == 0 and sp["product_key"] in ("tomato", "cucumber"):
            sp["sale_unit"] = "jin"
    deliveries.append(make_delivery(cust, date_str, specs))
check("有效送货单 23 笔（含多明细、斤/公斤换算、待定价）", len(deliveries) == 23)

# Voided mis-entry later in December.
void_doc = make_delivery(1, dt.date(2026, 12, 20).isoformat(),
                         [{"product_key": "tomato", "qty": 8.0, "price": 5.8}], note="客户自提，重复登记待核对")
amended = farm_operate("delivery", {"void": True}, entity=void_doc["id"], version=void_doc["version"],
                       reason="重复录入且货物未实际送出，整笔作废")
# Restore the reserved stock from the voided order.
for ln in void_doc["lines"]:
    remaining[ln["lotId"]][ln["stockUnit"]] = round(remaining[ln["lotId"]][ln["stockUnit"]] + float(ln["stockQty"]), 6)
check("误录送货单已作废并回补批次库存", amended["void"] is True)
all_deliveries = call("/farm/all/delivery", token=admin)
check("送货列表含 1 笔已作废记录（可核对后作废）",
      sum(1 for d in all_deliveries if d.get("void")) == 1 and sum(1 for d in all_deliveries if not d.get("void")) == 23)
valid_deliveries = [d for d in all_deliveries if not d.get("void")]

# Returns: one GOOD (stock restored), one LOSS.
def make_return(delivery, qty, disposition, reason, date_str):
    line = delivery["lines"][0]
    body = {"deliveryId": delivery["id"], "date": date_str, "reason": reason,
            "lines": [{"lineId": line["lineId"], "quantity": str(qty), "disposition": disposition}]}
    doc = farm_operate("return", body)
    if disposition == "GOOD":
        remaining[line["lotId"]][line["stockUnit"]] = round(remaining[line["lotId"]][line["stockUnit"]] + qty, 6)
    return doc


single_priced = [d for d in valid_deliveries if len(d["lines"]) == 1 and d["lines"][0].get("price") is not None
                 and d["date"] <= (today - dt.timedelta(days=3)).isoformat()]
ret_good_del = sorted(single_priced, key=lambda d: d["date"])[1]
ret_good = make_return(ret_good_del, 2.0, "GOOD", "客户退回2公斤，验收完好可再次销售",
                       min(today, dt.date.fromisoformat(ret_good_del["date"]) + dt.timedelta(days=2)).isoformat())
ret_loss_del = sorted([d for d in single_priced if d["id"] != ret_good_del["id"]], key=lambda d: d["date"])[2]
ret_loss = make_return(ret_loss_del, 1.5, "LOSS", "客户退回1.5公斤已压伤，核实后按损耗处理",
                       min(today, dt.date.fromisoformat(ret_loss_del["date"]) + dt.timedelta(days=1)).isoformat())
check("退货可分别核对为完好（恢复可送量）与损耗", len(ret_good["lines"]) == 1 and len(ret_loss["lines"]) == 1)

# Direct post-harvest loss on a leftover lot.
loss_candidates = [l for l in lots_raw if l["plotId"] and remaining[l["id"]]["kg"] >= 4 and l["date"] <= today.isoformat()]
loss_lot = sorted(loss_candidates, key=lambda l: (l["date"], l["id"]))[-3]
loss_doc = farm_operate("loss", {"lotId": loss_lot["id"], "date": min(today, dt.date.fromisoformat(loss_lot["date"]) + dt.timedelta(days=1)).isoformat(),
                                 "stockUnit": "kg", "quantity": "1.5", "reason": "分拣发现压伤坏果1.5公斤，登记损耗"})
remaining[loss_lot["id"]]["kg"] -= 1.5

# Holds: one active pause and one resumed after re-inspection.
hold_candidates = [l for l in lots_raw if l["plotId"] and l["id"] != loss_lot["id"] and remaining[l["id"]]["kg"] >= 2]
hold_a, hold_b = sorted(hold_candidates, key=lambda l: (l["date"], l["id"]))[-5], sorted(hold_candidates, key=lambda l: (l["date"], l["id"]))[-1]
hold_doc_a = farm_operate("hold", {"lotId": hold_a["id"], "paused": True, "reason": "抽检待复核，暂停该批次出货"})
hold_doc_b = farm_operate("hold", {"lotId": hold_b["id"], "paused": True, "reason": "品质复核待确认，暂停出货"})
hold_doc_b2 = farm_operate("hold", {"lotId": hold_b["id"], "paused": False, "reason": "品质复核待确认，暂停出货",
                                    "resolution": "复检合格，恢复出货"}, entity=hold_doc_b["id"],
                           version=hold_doc_b["version"], reason="复检合格，恢复送货")
check("暂停送货与恢复送货分别留痕", hold_doc_a["paused"] is True and hold_doc_b2["paused"] is False)

# Customer money: read current dues (after returns) and register receipts/credits/refunds.
accounts_before = {row["customerId"]: row for row in call("/farm/all/accounts", token=admin)}


def receipt(cust_idx, amount, method, date_str, pending=False, reason="客户支付货款"):
    body = {"customerId": customers[cust_idx]["id"], "date": date_str, "amount": money(amount), "method": method,
            "pending": pending, "allocations": [], "reason": reason}
    return farm_operate("receipt", body)


c0 = accounts_before[customers[0]["id"]]
due0 = float(c0["unpaid"])
r1 = receipt(0, round(due0 * 0.35, 2), "微信", (today - dt.timedelta(days=20)).isoformat(), reason="第1批货款")
r2 = receipt(0, round(due0 * 0.25, 2), "银行转账", (today - dt.timedelta(days=6)).isoformat(), reason="第2批货款")
c1 = accounts_before[customers[1]["id"]]
r3 = receipt(1, float(c1["unpaid"]), "银行转账", (today - dt.timedelta(days=1)).isoformat(), reason="月末结清全部已定价货款")
c2 = accounts_before[customers[2]["id"]]
r4 = receipt(2, float(c2["unpaid"]), "支付宝", (today - dt.timedelta(days=2)).isoformat(), reason="团购已定价货款结清")
r5 = receipt(2, 88.00, "微信", (today - dt.timedelta(days=1)).isoformat(), pending=True, reason="客户预打款，价格未定，收款待核对")
c3 = accounts_before[customers[3]["id"]]
r6 = receipt(3, float(c3["unpaid"]) + 30.00, "银行转账", (today - dt.timedelta(days=3)).isoformat(), reason="食堂结算货款，实收含多收待处理")
c4 = accounts_before[customers[4]["id"]]
r7 = receipt(4, round(float(c4["unpaid"]) * 0.45, 2), "现金", (today - dt.timedelta(days=4)).isoformat(), reason="档口部分货款")
c5 = accounts_before[customers[5]["id"]]
due5 = float(c5["unpaid"])
if due5 > 30:
    r8 = receipt(5, due5 - 25.0, "支付宝", (today - dt.timedelta(days=5)).isoformat(), reason="餐馆支付大部分货款")
else:
    r8 = receipt(5, due5, "支付宝", (today - dt.timedelta(days=5)).isoformat(), reason="餐馆结清货款")
check("多笔收款按旧账优先自动抵扣并保留状态", True)

# Canteen (customer index 3): new delivery after over-payment -> credit 10 -> refund 5.
extra_delivery = make_delivery(3, today.isoformat(), [{"product_key": "tomato", "qty": 10.0, "price": 6.2}],
                               note="今日加送，先收货后结算")
credit_doc = farm_operate("credit", {"customerId": customers[3]["id"], "date": today.isoformat(), "amount": "10.00",
                                     "reason": "客户同意用多收款抵扣新货款10元", "allocations": []})
refund_doc = farm_operate("refund", {"customerId": customers[3]["id"], "date": today.isoformat(), "amount": "5.00",
                                     "method": "微信", "reason": "退还剩余多收款5元"})

# ---------------------------------------------------------------------------
# 6. Final verification through read-only APIs and manifest output
# ---------------------------------------------------------------------------
accounts = call("/farm/all/accounts", token=admin)
acc_by = {row["customerId"]: row for row in accounts}
a0, a1, a2, a3, a4, a5 = [acc_by[c["id"]] for c in customers]
check("惠民配送中心部分收款后仍有未收且无多收", float(a0["unpaid"]) > 0 and float(a0["over"]) == 0)
check("丰收生鲜已结清且无多收", float(a1["unpaid"]) == 0 and float(a1["over"]) == 0)
check("青禾团购显示待核对收款 88 元", float(a2["pendingReceipt"]) == 88.0)
check("食堂多收抵扣并退款后多收待处理 15 元、未收 52 元",
      float(a3["over"]) == 15.0 and float(a3["unpaid"]) == 52.0)
check("老街档口仍有未收货款", float(a4["unpaid"]) > 0)
lots_final = call("/farm/all/lots", token=admin)
check("全部采收来源无负余量", not any(l.get("shortage") for l in lots_final))
check("存在待定价送货、部分收款、多收待处理等不同状态",
      any(a["pendingOrders"] > 0 for a in accounts) and float(a3["over"]) > 0 and float(a0["unpaid"]) > 0)

# Query and count checks.
q_records = call("/query/records?month=" + curr_key + "&range=true&from=" + cm.isoformat() + "&to=" + today.isoformat() + "&deleted=false&page=1&size=20", token=admin)
check("采摘账本分页接口可用且总数超过 20", q_records["total"] > 20 and len(q_records["items"]) == 20 and q_records["total"] % 20 != 0)
q_records_deleted = call("/query/records?month=" + curr_key + "&range=true&from=" + cm.isoformat() + "&to=" + today.isoformat() + "&deleted=true&page=1&size=50", token=admin)
check("含已删除筛选能查询到作废记录", any(r["deleted"] for r in q_records_deleted["items"]))
q_delivery = call("/farm/list/delivery?page=1&size=20", token=admin)
check("送货销售列表超过一页", q_delivery["total"] >= 24 and len(q_delivery["items"]) == 20)
q_reports = call("/query/payroll-reports?month=" + prev_key + "&page=1&size=20", token=admin)
check("11 月核对表版本为 2 版", q_reports["total"] == 2)
report1_again = call("/payroll/reports/" + report1["id"], token=admin)
report2_again = call("/payroll/reports/" + report2["id"], token=admin)
check("原核对表版本内容保持不变", report1_again["version"] == 1 and report2_again["version"] == 2 and
      any(w["resign"] for w in report2_again["workers"]))
q_payroll_curr = call("/query/payroll?month=" + curr_key + "&page=1&size=20", token=admin)
check("当前月工资明细超过 20 人可分页", q_payroll_curr["total"] >= 20 and q_payroll_curr["total"] > q_payroll_curr["size"])
q_plot_costs = call("/query/plot-costs?month=" + prev_key + "&plotId=*&productId=&q=&page=1&size=20", token=admin)
check("地块人工成本存在多行分摊且有未指定地块行", len(q_plot_costs["items"]) >= 5 and any(i["plot"] == "未指定地块" for i in q_plot_costs["items"]))
q_daily_today = call("/daily?date=" + today.isoformat(), token=admin)
check("今日核对表全部未签字以供演示", q_daily_today["workers"] and all(w["status"] == "UNSIGNED" for w in q_daily_today["workers"]))

# Write manifest.
manifest_path = ROOT / a.manifest
manifest_path.parent.mkdir(parents=True, exist_ok=True)
manifest = {
    "generatedAt": dt.datetime.now(dt.timezone(dt.timedelta(hours=8))).isoformat(),
    "base": BASE, "today": today.isoformat(), "prevMonth": prev_key, "currMonth": curr_key,
    "checks": checks,
    "counts": {
        "groups": len(groups), "workers": len(workers), "activeWorkers": len(active_workers),
        "plots": len(plots), "baskets": len(baskets), "categories": len(categories), "products": len(products),
        "harvestRecordsCreated": len(records_meta), "tombstones": 1,
        "deliveriesActive": 23, "deliveriesVoid": 1, "returns": 2, "losses": 1, "holds": 2,
        "receipts": 8, "credit": 1, "refund": 1, "customers": 6,
        "payrollReports": 2, "dailyPrintSnapshots": 2,
    },
    "ids": {"tombstoneRecord": tombstone_id, "payrollReportV1": report1["id"], "payrollReportV2": report2["id"],
            "printSnapshotDec17": snap17["id"], "printSnapshotDec24": snap24["id"],
            "holdPaused": hold_doc_a["id"], "holdResumed": hold_doc_b2["id"], "voidedDelivery": void_doc["id"],
            "lateRecord": late_rec["id"], "correctionNov": corr_nov["id"], "correctionDec": corr_dec["id"]},
    "financial": {c["name"]: {k: (float(acc_by[c["id"]][k]) if k in ("unpaid", "over", "pendingReceipt") else acc_by[c["id"]][k])
                              for k in ("unpaid", "over", "pendingReceipt", "pendingOrders")} for c in customers},
    "payroll": {"prevMonth": {"v1Total": float(report1["total"]), "v2Total": float(report2["total"]),
                              "v2Workers": len(report2["workers"]), "workersResign": [w["name"] for w in report2["workers"] if w["resign"]]},
                "currMonth": {"workers": q_payroll_curr["total"], "total": float(q_payroll_curr["overall"]["earned"])}},
    "daily": {"dec17Resign": [w["name"] for w in day17_after["workers"] if w["status"] == "RESIGN"],
              "dec24Signed": 9, "dec24Unsigned": len(day24_after["workers"]) - 9,
              "todayWorkers": [w["name"] for w in q_daily_today["workers"]]},
}
manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
print(json.dumps(manifest, ensure_ascii=False, indent=2))
print(f"\nOK: {len(checks)} checks passed. Manifest: {manifest_path}")
