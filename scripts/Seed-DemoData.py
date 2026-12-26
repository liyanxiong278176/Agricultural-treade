"""Write demo data for the current single-base harvest ledger through its public HTTP API.

Only targets the business backend (pass the current workspace API address). It refuses to run when the
business catalog already contains data, so it cannot duplicate or overwrite existing records.
"""
import argparse
import os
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
p.add_argument("--base", required=True)
p.add_argument("--manifest", default=".local/seed-20261226/manifest.json")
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
        excerpt = json.dumps(body, ensure_ascii=False)[:700] if body is not None and path != "/login" else ""
        raise AssertionError(f"{method or ('POST' if body is not None else 'GET')} {path} -> {status}: "
                             f"{raw.decode('utf-8', 'replace')} | body={excerpt}")
    return json.loads(raw.decode("utf-8")) if raw else None


def half(value):
    return round(value * 2) / 2


def money(value):
    return str(Decimal(str(value)).quantize(Decimal("0.01")))


def login(name):
    password = os.getenv(name.upper()+"_PASSWORD", "Farm@2026")
    return call("/login", {"username":name, "password":password})["token"]


admin = login("admin")
recorder2 = login("recorder2") if os.getenv("RECORDER2_PASSWORD") else admin
recorder = login("recorder") if os.getenv("RECORDER_PASSWORD") else admin

boot = call("/bootstrap", token=admin)
if boot["workers"] or boot["products"] or boot["plots"]:
    raise SystemExit("Business catalog already contains data; refusing to seed over existing records.")
epoch = boot["farmState"]["epoch"]
assert boot["farmState"]["enforced"] is True and epoch

today = dt.date(2026,12,26)
if dt.date.today()<today: raise SystemExit("Future sample dates")
cm = today.replace(day=1)
pm = (cm - dt.timedelta(days=1)).replace(day=1)


def next_month(d):
    return (d.replace(day=28) + dt.timedelta(days=4)).replace(day=1)


def month_days(first):
    nxt = next_month(first)
    return [first + dt.timedelta(days=i) for i in range((nxt - first).days)]


prev_key = pm.strftime("%Y-%m")
curr_key = cm.strftime("%Y-%m")
prev_days = [d for d in month_days(pm) if d.weekday() < 5]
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
groups = [catalog("groups", {"name": name}) for name in ["晨光组", "向阳组", "丰穗组"]]
workers_spec = [(name, f"13800003{i:03d}") for i,name in enumerate(
    "林志远 方晓燕 许文涛 杜小琴 宋新民 余秋兰 苏明辉 程小芳 沈海燕 陆青山 吕秀英 马志平 熊丽华 田永康 周春霞 贺文杰 朱雪梅 夏建平 董桂香 白云峰".split(),1)]
workers = []
for i, (name, phone) in enumerate(workers_spec):
    g = groups[i % 3]
    w = catalog("workers", {"name": name, "code": f"N{i + 1:03d}", "phone": phone,
                            "groupId": g["id"], "active": True})
    workers.append(w)
active_workers = [w for w in workers if w["active"]]
check("班组 3 个、工人 20 名", len(groups) == 3 and len(active_workers) == 20)

plots_spec = [
    ("东区一棚", "1200"), ("东区二棚", "900"),
     ("南区三棚", "760"), ("南区四棚", "820"),
    ("西区五棚", "1600"), ("西区六棚", "1400"),
]
plots = {name: catalog("plots", {"name": name, "areaM2": area}) for name, area in plots_spec}
check("地块 6 个且实际面积已维护", len(plots) == 6 and all(float(p["area_m2"]) > 0 for p in plots.values()))

baskets = [catalog("baskets", {"name": name, "weightKg": kg}) for name, kg in
           [("蓝色标准筐", "1.5"), ("绿色加深筐", "2.2"), ("轻型竹篮", "1.0")]]
for b in baskets:
    b["weight"] = float(b["weight_kg"])
    b["revision"] = int(b["revision"])
check("筐重配置 3 种并写入版本记录", len(baskets) == 3)

categories = {name: catalog("categories", {"name": name}) for name in ["茄果类", "瓜类", "豆类", "叶菜类"]}
product_specs = [
    dict(key="tomato", name="粉果番茄", cat="茄果类", warn_kg="130", warn_pieces=None,
         plots=["东区一棚"]),
    dict(key="cucumber", name="水果黄瓜", cat="瓜类", warn_kg=None, warn_pieces="9",
         plots=["东区二棚"]),
    dict(key="pepper", name="青尖椒", cat="茄果类", warn_kg="45", warn_pieces=None,
         plots=["南区三棚"]),
    dict(key="eggplant", name="圆茄", cat="茄果类", warn_kg=None, warn_pieces="8",
         plots=["南区四棚"]),
    dict(key="cowpea", name="长豆角", cat="豆类", warn_kg=None, warn_pieces=None,
         plots=["西区五棚"]),
    dict(key="choy", name="上海青", cat="叶菜类", warn_kg="50", warn_pieces=None,
         plots=["西区六棚"]),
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

base_effective = "2026-10-01"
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
# 2. Harvest records across the three months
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
all_days = [d for d in month_days(dt.date(2026,10,1)) if d.weekday()<5] + prev_days + curr_days
for day_idx, day in enumerate(all_days):
    start = (day_idx * 5) % len(active_workers)
    am_workers = [active_workers[(start + i) % len(active_workers)] for i in range(14)]
    pm_workers = [am_workers[i] for i in (0, 2, 4, 6, 8)]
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
check("历史与当日采摘记录 1000+ 笔", len(records_meta) >= 1000)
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

live_meta = [m for m in records_meta if m["id"] != tombstone_id]

# New month pricing: tomato month-wide increase and cucumber decrease from a future-within-month date.
publish_rule(products["tomato"]["id"], cm.isoformat(), tomato_rule_new,
             "12月番茄装筐及散果单价上调，按整月追溯执行", "MONTH")
cuke_date = cm.replace(day=10).isoformat()
publish_rule(products["cucumber"]["id"], cuke_date, cucumber_rule_new,
             "散称黄瓜自12月10日起单价下调，此前按原价", "FROM_DATE")
check("产品计费规则已发布多版本（番茄、黄瓜各 2 版）", len(call("/bootstrap",token=admin)["rules"])==8)

corr_nov = next(m for m in live_meta if m["date"] == prev_days[-2].isoformat() and m["productKey"] == "tomato" and m["period"] == "AM")
new_inputs = {"quantities": {}, "totalWeight": round(corr_nov["net"]["totalWeight"] + 6.5, 3), "weightUnit": "kg"}
resp = call("/records/operate", {"operationId": uid(), "action": "UPDATE", "recordId": corr_nov["id"],
                                 "workerId": corr_nov["workerId"], "workDate": corr_nov["date"], "period": "AM",
                                 "productId": products["tomato"]["id"], "inputs": new_inputs, "note": corr_nov["note"],
                                 "version": corr_nov["version"], "reason": "核对称重单，原少记6.5公斤，更正累计量",
                                 "entry": {"mode": "CORRECT", "groupId": corr_nov["groupId"], "plotId": corr_nov["plotId"], "inputs": new_inputs},
                                 "epoch": epoch}, admin)
corr_nov["version"] = int(resp["record"]["version"])
check("往日采摘留痕更正", corr_nov["version"] == 2)

# Late record on the 29th of previous month (past date -> note required).
late_date = (next_month(pm) - dt.timedelta(days=2))
late_worker = active_workers[7]
late_inputs = {"quantities": {"weight": 24.0}, "totalWeight": None, "weightUnit": "kg"}
late_op = {"operationId": uid(), "action": "CREATE", "recordId": uid(), "workerId": late_worker["id"],
           "workDate": late_date.isoformat(), "period": "AM", "productId": products["pepper"]["id"],
           "inputs": late_inputs, "note": "补录：11月29日漏记青尖椒采摘，按交筐单核对补登", "version": None,
           "reason": "", "entry": {"mode": "ADD", "groupId": late_worker["group_id"], "plotId": plots["南区三棚"]["id"],
                                    "inputs": late_inputs}, "epoch": epoch}
late_rec = call("/records/operate", late_op, recorder)["record"]
check("往日月末漏记可填写说明补录", late_rec["id"] and late_rec["work_date"] == late_date.isoformat())

def farm_operate(kind, body, entity=None, version=None, reason="", token=admin):
    req = {"operationId": uid(), "kind": kind, "id": entity or uid(), "epoch": epoch, "body": body}
    if version is not None:
        req["version"] = version
    if reason:
        req["reason"] = reason
    return call("/farm/operate", req, token)["document"]


# Product sales and current-account balances
def seed_sales():
    names = "桥西生鲜 城南菜市 绿田配送 兴隆饭店 山水食堂 朝阳果蔬 邻里鲜选 金禾商贸 湖畔超市 松林餐厅".split()
    contacts = "杨倩 顾峰 林伟 贾慧 孙宏 蔡华 陈敏 丁晨 汪平 胡清".split()
    customers = [farm_operate("customer", {
        "name": name, "contact": contacts[i], "phone": f"13900004{i:03d}",
        "address": f"丰年路{16+i*7}号", "active": True
    }) for i, name in enumerate(names)]
    orders = []
    rng = random.Random(20261226)
    for i in range(85):
        day = (dt.date(2026,10,3)+dt.timedelta(days=i)).isoformat()
        customer = customers[i % 10]["id"]
        lines = []
        for j in range(2 if i % 4 == 0 else 1):
            k = (i+j) % 6
            key = ["tomato","cucumber","pepper","eggplant","cowpea","choy"][k]
            unit = "piece" if k == 3 else "kg"
            qty = rng.randint(3,6) if unit == "piece" else rng.randint(10,35)
            price = [5.2,4.6,7.5,38,6.8,3.6][k] + rng.randint(-3,3)/10
            lines.append({"lineId":uid(),"productId":products[key]["id"],
                          "stockUnit":unit,"saleUnit":unit,"stockQty":qty,"saleQty":qty,
                          "price":"" if i == 82 else round(price,2)})
        body = {"customerId":customer,"date":day,"lines":lines}
        if i < 70:
            body["method"] = ["微信","转账","现金"][i%3]
            body["collected"] = money(sum(x["saleQty"] * x["price"] for x in lines))
        orders.append(farm_operate("delivery",body))
        if i in (70,72):
            farm_operate("return",{"deliveryId":orders[-1]["id"],"date":day,"reason":"到货复核退回",
                "lines":[{"lineId":lines[0]["lineId"],"quantity":2,"disposition":"GOOD" if i==70 else "LOSS"}]})
        if i == 71:
            farm_operate("receipt",{"customerId":customer,"date":day,"amount":"50.00","method":"微信"})
        if i == 73:
            farm_operate("receipt",{"customerId":customer,"date":day,"amount":"350.00","method":"转账"})
            farm_operate("refund",{"customerId":customer,"date":day,"amount":"20.00","method":"转账","reason":"退还部分预付款"})
        if i % 10 == 0:
            print("deliveries",i+1,flush=True)


seed_sales()
accounts = call("/farm/all/accounts",token=admin)
manifest_path = ROOT / a.manifest
manifest_path.parent.mkdir(parents=True,exist_ok=True)
manifest_path.write_text(json.dumps({"date":str(today),"workers":len(workers),"plots":len(plots),
    "products":len(products),"accounts":accounts,"checks":checks},ensure_ascii=False,indent=2),encoding="utf-8")
