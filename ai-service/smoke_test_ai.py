"""Smoke test for the local CPU AI demo service (stdlib only)."""
import json
import urllib.error
import urllib.request

BASE = "http://127.0.0.1:8001"
CATALOG = json.load(open("data/catalog.json", encoding="utf-8"))
DISH_BY_ID = {int(d["id"]): d for d in CATALOG["dishes"]}


def call(path, payload=None):
    data = None if payload is None else json.dumps(payload, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(BASE + path, data=data, headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        return exc.code, json.loads(exc.read().decode("utf-8"))


status, health = call("/health")
assert status == 200 and health["status"] == "ok" and health["version"] == "1.1.0"
print("health:", health)
status, meta = call("/meta")
assert status == 200 and meta["realData"]["sufficient"]["ordersUsableForTimeSeries"] is False
assert meta["recommendation"]["metrics"]["ranking"]["model"]["k"] == 10
print("meta:", {
    "sentiment": {k: meta["sentiment"]["metrics"]["model"][k] for k in ("accuracy", "f1Macro")},
    "demand": {k: meta["demand"]["metrics"]["model"][k] for k in ("mae", "rmse")},
    "recommend": meta["recommendation"]["metrics"]["ranking"]["model"],
})

METRICS = json.load(open("models/metrics.json", encoding="utf-8"))
expected_counts = {int(k): int(v) for k, v in METRICS["recommendation"]["legalComboCountByTag"].items()}
for tag_id, expected in expected_counts.items():
    tag = next(t for t in CATALOG["healthTags"] if int(t["id"]) == tag_id)
    forbidden = [x for x in str(tag.get("forbiddenIngredients") or "").replace("，", ",").replace("、", ",").split(",") if x]
    status, rec = call("/recommend", {"healthTagId": tag_id, "page": 1, "pageSize": 6, "maxDishes": 4})
    assert status == 200, rec
    assert rec["eligibleCount"] == expected, (tag_id, rec["eligibleCount"])
    assert rec["page"] == 1 and rec["pageSize"] == 6
    assert rec["totalPages"] == (expected + 5) // 6
    assert rec["hasPrevious"] is False and rec["hasNext"] == (rec["totalPages"] > 1)
    assert len(rec["results"]) == min(6, expected)
    assert rec["synthetic"] is True and rec["disclaimer"]
    if expected == 0:
        assert rec["totalPages"] == 0 and rec["results"] == []
        print(f"recommend tag={tag_id}: eligible=0, 当前阈值下无合法3/4菜组合")
        continue
    tag = rec["tag"]
    effective_cost_cap = min(float(tag["maxCost"]), 30.0)
    bounds = [
        ("protein", "minProtein", "maxProtein"),
        ("fat", "minFat", "maxFat"),
        ("carb", "minCarb", "maxCarb"),
        ("sodium", "minSodium", "maxSodium"),
        ("fiber", "minFiber", "maxFiber"),
    ]
    has_nutrient_bounds = any(tag.get(min_key) is not None or tag.get(max_key) is not None for _, min_key, max_key in bounds)
    for rank, item in enumerate(rec["results"], start=1):
        n = item["nutrition"]
        assert item["rank"] == rank
        assert tag["minKcal"] <= n["kcal"] <= tag["maxKcal"]
        assert n["cost"] <= effective_cost_cap
        for nutrient, min_key, max_key in bounds:
            lower, upper = tag.get(min_key), tag.get(max_key)
            if lower is not None:
                assert n[nutrient] >= float(lower), (tag_id, nutrient, n[nutrient], "低于下限", lower)
            if upper is not None:
                assert n[nutrient] <= float(upper), (tag_id, nutrient, n[nutrient], "超过上限", upper)
        categories = item["categories"]
        assert len(item["dishIds"]) in (3, 4) and len(set(item["dishIds"])) == len(item["dishIds"])
        assert len(categories) == len(item["dishIds"])
        for dish_id, category in zip(item["dishIds"], categories):
            dish = DISH_BY_ID[int(dish_id)]
            assert dish["category"] == category
            haystack = f"{dish.get('ingredients', '')},{dish.get('tabooTags', '')}"
            assert not any(term in haystack for term in forbidden), (tag_id, dish_id, forbidden)
        assert item["reasons"] and item["positiveModelFactors"]
        assert any("通过硬性约束" in r for r in item["reasons"])
        assert any("软偏好" in r for r in item["reasons"])
        if has_nutrient_bounds:
            assert any("标签配置的总营养限制（按菜谱合计）" in r for r in item["reasons"])
        else:
            assert any("该标签未额外配置总营养数值上下限" in r for r in item["reasons"])
    scores = [x["score"] for x in rec["results"]]
    assert scores == sorted(scores, reverse=True)
    if expected > 6:
        status, page2 = call("/recommend", {"healthTagId": tag_id, "page": 2, "pageSize": 6, "maxDishes": 4})
        assert status == 200 and page2["page"] == 2 and page2["hasPrevious"] is True
        assert [x["rank"] for x in page2["results"]] == list(range(7, min(12, expected) + 1))
        assert not ({tuple(x["dishIds"]) for x in rec["results"]} & {tuple(x["dishIds"]) for x in page2["results"]})
    status, last = call("/recommend", {"healthTagId": tag_id, "page": 999999, "pageSize": 6, "maxDishes": 4})
    assert status == 200 and last["page"] == last["totalPages"] and last["hasNext"] is False
    assert len(last["results"]) == (expected - 1) % 6 + 1
    print(f"recommend tag={tag_id}: eligible={expected}, pages={rec['totalPages']}, first6=", [x["dishNames"] for x in rec["results"]])

status, fc = call("/forecast", {"days": 7})
assert status == 200 and fc["days"] == 7 and len(fc["rows"]) == 21
assert fc["startDate"] == "2026-12-29" and fc["endDate"] == "2027-01-04"
assert all(r["total"] == r["normal"] + r["special"] and r["total"] >= 0 for r in fc["rows"])
print("forecast:", fc["rows"][:3], "total7days=", sum(x["total"] for x in fc["rows"]))

texts = ["味道很好，分量足，配送快，下次还点", "太咸了，口味重，吃不下", "", "还可以，正常"]
status, sa = call("/review-analysis", {"reviews": [{"id": i + 1, "text": t} for i, t in enumerate(texts)]})
assert status == 200 and len(sa["results"]) == 4
assert sa["results"][0]["label"] == "POSITIVE"
assert sa["results"][1]["label"] == "NEGATIVE" and sa["results"][1]["evidence"]
assert sa["results"][2]["status"] == "NO_TEXT"
assert sa["results"][1]["themes"]
print("sentiment:")
for r in sa["results"]:
    print("  ", r.get("id"), r.get("status"), r.get("labelZh"), r.get("confidence"), [x["theme"] for x in r.get("themes", [])])
    if r.get("status") == "OK":
        print("     topics:", [x["label"] for x in r.get("topics", [])])

status, bad = call("/recommend", {"healthTagId": 999})
assert status == 400 and "error" in bad
status, bad = call("/recommend", {"healthTagId": 1, "page": 0})
assert status == 200 and bad["page"] == 1
status, bad = call("/forecast", {"days": "x"})
assert status == 400 and "error" in bad
print("ALL AI SMOKE TESTS PASSED")
