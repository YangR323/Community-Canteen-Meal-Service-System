"""Lightweight local AI demo service (standard-library HTTP server).

Default address: http://127.0.0.1:8001
All models are CPU-only traditional ML artifacts trained by train_ai.py.
"""
from __future__ import annotations

import json
import hashlib
import math
import os
import sys
import traceback
from datetime import date, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from itertools import combinations
from pathlib import Path

import joblib
import numpy as np

import train_ai
from train_ai import (
    DATA, MEALS, MEAL_ZH, MODELS, NEG_WORDS, POS_WORDS, REC_FEATURE_ZH,
    REC_FEATURES, REC_NUTRIENT_BOUNDS, THEME_KEYWORDS, conflict_reason, combo_features, combo_hard_ok,
    demand_vector, split_tokens,
)

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

# The topic analyzer was pickled while train_ai.py ran as a script, so joblib
# records it as __main__.domain_topic_tokens.  Re-attach the same function
# before loading; this keeps the saved model usable without retraining.
setattr(sys.modules["__main__"], "domain_topic_tokens", train_ai.domain_topic_tokens)

VERSION = "1.1.0"
METRICS = json.loads((MODELS / "metrics.json").read_text(encoding="utf-8"))
SENTIMENT = joblib.load(MODELS / "sentiment_model.joblib")
DEMAND = joblib.load(MODELS / "demand_model.joblib")
RECOMMEND = joblib.load(MODELS / "recommend_model.joblib")
CATALOG = json.loads((DATA / "catalog.json").read_text(encoding="utf-8"))
WEEKDAY_ZH = ["星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日"]
DISCLAIMER = "当前真实样本不足，模型使用固定随机种子合成演示数据训练；结果仅作课程演示与辅助参考，不代表真实预测效果，须人工复核。"
_RECOMMEND_CACHE: dict[tuple[int, int], list[tuple[float, list[float], tuple[dict, ...]]]] = {}


class BadRequest(ValueError):
    pass


def analyze_text(text: str) -> dict:
    text = (text or "").strip()
    if not text:
        raise BadRequest("评价文字为空，无法分析")
    pipeline = SENTIMENT["pipeline"]
    proba = pipeline.predict_proba([text])[0]
    classes = [str(c) for c in pipeline.classes_]
    ranked = sorted(zip(classes, proba), key=lambda x: x[1], reverse=True)
    label, confidence = ranked[0]
    evidence = [w for w in POS_WORDS + NEG_WORDS if w in text]
    themes = []
    for theme, words in THEME_KEYWORDS.items():
        hits = [w for w in words if w in text]
        if hits:
            themes.append({"theme": theme, "hits": hits})
    themes.sort(key=lambda x: len(x["hits"]), reverse=True)
    # Unsupervised NMF topic weights over a curated domain vocabulary.
    topic_sparse = SENTIMENT["topicVectorizer"].transform([text])
    weights = SENTIMENT["nmf"].transform(topic_sparse)[0]
    total = float(weights.sum())
    topics = []
    topic_meta = {int(x["topicId"]): x for x in SENTIMENT["topicTerms"]}
    if total > 0:
        for idx in weights.argsort()[::-1][:2]:
            share = float(weights[idx] / total)
            if share >= 0.05:
                topics.append({
                    "topicId": int(idx), "label": topic_meta[int(idx)]["label"],
                    "topTerms": topic_meta[int(idx)]["topTerms"][:5], "share": round(share, 4),
                })
    return {
        "label": label, "labelZh": SENTIMENT["labelZh"][label], "confidence": round(float(confidence), 4),
        "probabilities": {k: round(float(v), 4) for k, v in zip(classes, proba)},
        "evidence": evidence, "themes": themes, "topics": topics,
        "explanation": [f"模型倾向“{SENTIMENT['labelZh'][label]}”，置信度 {confidence:.1%}"]
                       + ([f"命中情绪词：{'、'.join(evidence[:5])}"] if evidence else [])
                       + ([f"识别主题：{'、'.join(x['theme'] for x in themes[:2])}"] if themes else []),
        "model": "TF-IDF + 逻辑回归 / NMF主题", "synthetic": True, "disclaimer": DISCLAIMER,
    }


def forecast(days: int) -> dict:
    days = max(1, min(14, int(days)))
    last = date.fromisoformat(DEMAND["lastDate"])
    model = DEMAND["model"]
    rows = []
    for offset in range(1, days + 1):
        d = last + timedelta(days=offset)
        day_index = int(DEMAND["lastDayIndex"]) + offset
        for meal in MEALS:
            normal = max(0, int(round(float(model.predict([demand_vector(day_index, d, meal, 0)])[0]))))
            special = max(0, int(round(float(model.predict([demand_vector(day_index, d, meal, 1)])[0]))))
            rows.append({
                "date": d.isoformat(), "weekday": WEEKDAY_ZH[d.weekday()], "mealType": meal,
                "mealLabel": MEAL_ZH[meal], "normal": normal, "special": special, "total": normal + special,
            })
    return {
        "startDate": (last + timedelta(days=1)).isoformat(), "endDate": (last + timedelta(days=days)).isoformat(),
        "historyEnd": last.isoformat(), "days": days, "rows": rows,
        "featureImportance": DEMAND["featureImportance"][:6],
        "explanation": ["预测特征：长期趋势、特殊人群、餐次、周末、星期几及其交互项。",
                        f"历史演示数据截至 {last.isoformat()}；最近的显著因素："
                        + "、".join(f"{x['label']}（{'正向' if x['coefficient'] > 0 else '负向'}）" for x in DEMAND["featureImportance"][:3])],
        "model": "Ridge 线性回归", "synthetic": True, "disclaimer": DISCLAIMER,
        "metrics": METRICS["demand"]["metrics"],
    }


def ranked_combinations(tag: dict, max_dishes: int):
    """Return every hard-rule-legal combination, ranked by the synthetic model.

    The catalog and model are immutable until service restart, so cache the
    ranking per (tag, maxDishes). Subsequent pages only slice this list.
    """
    cache_key = (int(tag["id"]), max_dishes)
    if cache_key in _RECOMMEND_CACHE:
        return _RECOMMEND_CACHE[cache_key]
    dishes = CATALOG["dishes"]
    model = RECOMMEND["model"]
    combos = []
    feature_rows = []
    for size in range(3, max_dishes + 1):
        for combo in combinations(dishes, size):
            if not combo_hard_ok(combo, tag):
                continue
            combos.append(combo)
            feature_rows.append(combo_features(combo, tag))
    if combos:
        scores = model.predict_proba(np.asarray(feature_rows, dtype=float))[:, 1]
        eligible = [(float(score), feats, combo) for score, feats, combo in zip(scores, feature_rows, combos)]
    else:
        eligible = []

    def tie_digest(item) -> str:
        return hashlib.sha1(",".join(str(d["id"]) for d in item[2]).encode()).hexdigest()[:12]

    # Scores differing only in the 5th decimal are a tie for display purposes;
    # a stable digest avoids pages clustering on lexicographically adjacent IDs.
    eligible.sort(key=lambda x: (-round(x[0], 4), tie_digest(x)))
    _RECOMMEND_CACHE[cache_key] = eligible
    return eligible


def nutrient_limit_reason(tag: dict) -> str:
    parts = []
    for _, label, unit, min_key, max_key in REC_NUTRIENT_BOUNDS:
        lower, upper = tag.get(min_key), tag.get(max_key)
        if lower is not None and upper is not None:
            parts.append(f"{label} {float(lower):g}–{float(upper):g}{unit}")
        elif lower is not None:
            parts.append(f"{label} ≥ {float(lower):g}{unit}")
        elif upper is not None:
            parts.append(f"{label} ≤ {float(upper):g}{unit}")
    return "；标签配置的总营养限制（按菜谱合计）：" + "、".join(parts) if parts else "；该标签未额外配置总营养数值上下限"


def recommend(payload: dict) -> dict:
    try:
        tag_id = int(payload.get("healthTagId"))
    except Exception as exc:
        raise BadRequest("请选择有效的健康标签") from exc
    max_dishes = max(3, min(4, int(payload.get("maxDishes") or 4)))
    page_size = max(1, min(20, int(payload.get("pageSize") or 6)))
    tag = next((x for x in CATALOG["healthTags"] if int(x["id"]) == tag_id), None)
    if not tag:
        raise BadRequest("健康标签不存在或已停用")
    eligible = ranked_combinations(tag, max_dishes)
    eligible_count = len(eligible)
    total_pages = math.ceil(eligible_count / page_size) if eligible_count else 0
    page = max(1, min(int(payload.get("page") or 1), total_pages or 1))
    offset = (page - 1) * page_size
    page_items = eligible[offset:offset + page_size]
    model = RECOMMEND["model"]
    scale = model.named_steps["scale"]
    clf = model.named_steps["clf"]

    def explain(score: float, feats: list[float], combo: tuple[dict, ...]) -> dict:
        nutrition = [d["nutrition"] for d in combo]
        kcal, cost = sum(float(n["kcal"]) for n in nutrition), sum(float(d["unitCost"]) for d in combo)
        target = (float(tag["minKcal"]) + float(tag["maxKcal"])) / 2.0
        max_cost = min(float(tag["maxCost"]), 30.0)
        cats = [d["category"] for d in combo]
        z = scale.transform([feats])[0]
        contrib = clf.coef_[0] * z
        ordered = sorted(range(len(REC_FEATURES)), key=lambda i: contrib[i], reverse=True)
        positives = [{"feature": REC_FEATURES[i], "label": REC_FEATURE_ZH[REC_FEATURES[i]], "contribution": round(float(contrib[i]), 3)}
                     for i in ordered if contrib[i] > 0][:2]
        concerns = [{"feature": REC_FEATURES[i], "label": REC_FEATURE_ZH[REC_FEATURES[i]], "contribution": round(float(contrib[i]), 3)}
                    for i in reversed(ordered) if contrib[i] < 0][:1]
        reasons = [
            f"通过硬性约束：无禁忌冲突，总热量 {kcal:.0f} kcal（范围 {float(tag['minKcal']):.0f}–{float(tag['maxKcal']):.0f}，目标约 {target:.0f}），成本 {cost:.1f} 元 ≤ {max_cost:.1f} 元（标签预算与单餐30元上限取较低者）"
            + nutrient_limit_reason(tag),
            f"搭配：{len(combo)} 道菜，{len(set(cats))} 类（主食 {cats.count('主食')}、素菜 {cats.count('素菜')}、荤菜 {cats.count('荤菜')}、汤品 {cats.count('汤品')}）；汤品与荤素数量是软偏好，不是硬门槛",
            f"营养合计：蛋白质 {sum(float(n['protein']) for n in nutrition):.1f}g、脂肪 {sum(float(n['fat']) for n in nutrition):.1f}g、碳水 {sum(float(n['carb']) for n in nutrition):.1f}g、钠 {sum(float(n['sodium']) for n in nutrition):.0f}mg、膳食纤维 {sum(float(n['fiber']) for n in nutrition):.1f}g",
        ]
        return {
            "rank": 0, "score": round(score, 4),
            "dishIds": [int(d["id"]) for d in combo], "dishNames": [d["dishName"] for d in combo],
            "categories": cats,
            "nutrition": {
                "kcal": round(kcal, 1), "cost": round(cost, 2),
                "protein": round(sum(float(n["protein"]) for n in nutrition), 1),
                "fat": round(sum(float(n["fat"]) for n in nutrition), 1),
                "carb": round(sum(float(n["carb"]) for n in nutrition), 1),
                "sodium": round(sum(float(n["sodium"]) for n in nutrition), 1),
                "fiber": round(sum(float(n["fiber"]) for n in nutrition), 1),
            },
            "reasons": reasons, "positiveModelFactors": positives, "mainConcern": concerns[0] if concerns else None,
            "_feats": feats,
        }

    results = []
    for rank, (score, feats, combo) in enumerate(page_items, start=offset + 1):
        item = explain(score, feats, combo)
        item["rank"] = rank
        item.pop("_feats", None)
        results.append(item)
    baseline = sorted(eligible, key=lambda x: (x[1][0], -x[0]))[:3]
    baseline_names = [[d["dishName"] for d in combo] for _, _, combo in baseline]
    return {
        "tag": {"id": int(tag["id"]), "tagCode": tag["tagCode"], "tagName": tag["tagName"],
                "minKcal": float(tag["minKcal"]), "maxKcal": float(tag["maxKcal"]), "maxCost": float(tag["maxCost"]),
                "forbiddenIngredients": tag.get("forbiddenIngredients") or "",
                **{k: tag.get(k) for _, _, _, k, _ in REC_NUTRIENT_BOUNDS},
                **{k: tag.get(k) for _, _, _, _, k in REC_NUTRIENT_BOUNDS}},
        "maxDishes": max_dishes, "eligibleCount": eligible_count,
        "page": page, "pageSize": page_size, "totalPages": total_pages,
        "hasPrevious": page > 1, "hasNext": page < total_pages, "results": results,
        "baselineTop": baseline_names,
        "hardRule": "先按健康标签的禁忌食材/候选菜禁忌标签、总热量、标签预算与单餐30元上限、每份3–4道不同菜品过滤；标签配置的总蛋白质、脂肪、碳水、钠、膳食纤维上下限也按菜谱合计硬性校验（留空不限）；主食、汤品与分类搭配为软偏好，素荤数量与是否含汤都不作硬性规定。",
        "explanation": "全部通过硬性约束的组合按模型排序分逐页展示；每组给出规则校验、营养/成本事实与模型主要正向因素。排序不是人工确认或发布。",
        "model": "规则过滤 + 逻辑回归排序", "modelNote": "排序模型使用合成演示偏好标签，仅用于说明可解释的AI排序流程。",
        "synthetic": True, "disclaimer": DISCLAIMER,
        "modelFactors": RECOMMEND["coefficients"][:5],
        "metrics": METRICS["recommendation"]["metrics"]["ranking"],
    }


def meta() -> dict:
    s, d, r = METRICS["sentiment"], METRICS["demand"], METRICS["recommendation"]
    return {
        "version": VERSION, "realData": METRICS["dataSource"],
        "sentiment": {"model": s["model"], "metrics": s["metrics"], "topics": s["topics"], "limitations": s["limitations"]},
        "demand": {"model": d["model"], "metrics": d["metrics"], "features": d["featureImportance"], "limitations": d["limitations"]},
        "recommendation": {"model": r["model"], "metrics": r["metrics"], "coefficients": r["coefficients"], "limitations": r["limitations"]},
        "disclaimer": DISCLAIMER,
    }


class Handler(BaseHTTPRequestHandler):
    server_version = "CanteenAIDemo/1.1"

    def log_message(self, fmt, *args):
        sys.stderr.write("[ai] " + fmt % args + "\n")

    def send_json(self, code: int, body: dict) -> None:
        raw = json.dumps(body, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def read_json(self) -> dict:
        length = int(self.headers.get("Content-Length") or 0)
        if length > 2_000_000:
            raise BadRequest("请求体过大")
        raw = self.rfile.read(length) if length else b"{}"
        try:
            data = json.loads(raw.decode("utf-8"))
        except Exception as exc:
            raise BadRequest("请求体不是有效JSON") from exc
        if not isinstance(data, dict):
            raise BadRequest("请求体必须为JSON对象")
        return data

    def do_GET(self):
        try:
            if self.path.rstrip("/") == "/health":
                self.send_json(200, {"status": "ok", "version": VERSION, "models": ["sentiment", "demand", "recommendation"], "synthetic": True})
            elif self.path.rstrip("/") == "/meta":
                self.send_json(200, meta())
            else:
                self.send_json(404, {"error": "接口不存在"})
        except Exception as exc:
            self.send_json(500, {"error": str(exc)})

    def do_POST(self):
        try:
            path = self.path.rstrip("/")
            payload = self.read_json()
            if path == "/review-analysis":
                reviews = payload.get("reviews")
                if not isinstance(reviews, list):
                    raise BadRequest("reviews 必须为数组")
                results = []
                for item in reviews[:50]:
                    rid = item.get("id") if isinstance(item, dict) else None
                    text = item.get("text", "") if isinstance(item, dict) else ""
                    try:
                        analysis = analyze_text(text)
                        results.append({"id": rid, "status": "OK", **analysis})
                    except BadRequest:
                        results.append({"id": rid, "status": "NO_TEXT", "message": "无文字反馈，无法进行文本分析"})
                self.send_json(200, {"results": results, "metrics": METRICS["sentiment"]["metrics"],
                                     "synthetic": True, "disclaimer": DISCLAIMER})
            elif path == "/recommend":
                self.send_json(200, recommend(payload))
            elif path == "/forecast":
                self.send_json(200, forecast(int(payload.get("days") or 7)))
            else:
                self.send_json(404, {"error": "接口不存在"})
        except BadRequest as exc:
            self.send_json(400, {"error": str(exc)})
        except (ValueError, TypeError) as exc:
            self.send_json(400, {"error": f"参数错误：{exc}"})
        except Exception as exc:
            traceback.print_exc()
            self.send_json(500, {"error": f"AI服务内部错误：{exc}"})


if __name__ == "__main__":
    host = os.getenv("CANTEEN_AI_HOST", "127.0.0.1")
    port = int(os.getenv("CANTEEN_AI_PORT", "8001"))
    server = ThreadingHTTPServer((host, port), Handler)
    print(f"[canteen-ai] listening on http://{host}:{port} (synthetic demo models, CPU)", flush=True)
    server.serve_forever()
