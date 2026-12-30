"""Train and evaluate three lightweight, CPU-only AI demos.

Important: the real canteen database is far too small for supervised training
(see data/real_snapshot.json). This script therefore trains only on synthetic
demo data with a fixed seed, using the real health tags and dishes as catalogue
inputs for the rule-constrained recommender. The API and UI label these outputs
as demo / AI assistance, never as production predictions.
"""
from __future__ import annotations

import hashlib
import json
import math
import random
from collections import Counter
from datetime import date, timedelta
from itertools import combinations
from pathlib import Path

import joblib
import numpy as np
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.decomposition import NMF
from sklearn.feature_selection import f_classif
from sklearn.linear_model import LogisticRegression, Ridge
from sklearn.metrics import accuracy_score, precision_recall_fscore_support
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler

HERE = Path(__file__).resolve().parent
DATA = HERE / "data"
MODELS = HERE / "models"
SEED = 42
LABELS = ["NEGATIVE", "NEUTRAL", "POSITIVE"]
LABEL_ZH = {"NEGATIVE": "负面", "NEUTRAL": "中性", "POSITIVE": "正面"}
MEALS = ["BREAKFAST", "LUNCH", "DINNER"]
MEAL_ZH = {"BREAKFAST": "早餐", "LUNCH": "午餐", "DINNER": "晚餐"}


def pct(value: float) -> float:
    return round(float(value), 4)


# ---------------------------------------------------------------------------
# 1. Satisfaction text: TF-IDF char n-grams + LogisticRegression + NMF topics
# ---------------------------------------------------------------------------
ASPECT_TEMPLATES = {
    "口味": {
        2: ["味道很好，很合我的胃口", "口味正合适，不咸不淡", "饭菜很香，吃着有滋味", "调味很用心，口感不错", "味道鲜美，我很喜欢"],
        0: ["太咸了，齁得慌", "口味太淡，一点味道都没有", "太油腻了，吃着反胃", "味道很怪，难以接受", "又油又咸，非常难吃"],
        1: ["口味一般，没有特别的感觉", "味道正常，普普通通", "咸淡基本能接受", "和平时吃的差不多", "口味还行，没什么惊喜"],
    },
    "分量": {
        2: ["分量很足，吃得很饱", "这份量够大，非常实在", "饭菜给的很多，完全够吃", "分量刚刚好，吃得很满足", "量很足，性价比很高"],
        0: ["分量太少，根本吃不饱", "饭给得太少，几口就没了", "这点量完全不够吃", "菜量很小，感觉不划算", "分量缩水了，吃不饱"],
        1: ["分量一般，勉强够吃", "份量普通，不多不少", "分量适中，还算正常", "量不算少也不算多", "分量还可以"],
    },
    "温度": {
        2: ["饭菜温度刚好，很热乎", "送来的饭还是热的，很新鲜", "温度合适，入口很舒服", "饭菜很新鲜，热腾腾的", "拿到手还是温热的，很好"],
        0: ["饭菜都凉了，不太新鲜", "送到的时候已经冷了", "饭菜不够热，吃着不舒服", "感觉不新鲜，温度太低", "汤都凉透了"],
        1: ["温度一般，不算凉也不算热", "饭菜温温的，还行", "温度和平时差不多", "热度普通，可以接受", "没有太注意温度"],
    },
    "配送": {
        2: ["送餐很快，配送员服务态度很好", "下单没多久就送到了，服务周到", "配送及时，服务很热情", "送得很快，还帮忙送到门口", "服务态度好，送餐很准时"],
        0: ["送餐太慢了，等了很久", "配送服务态度很差", "等了很长时间才送到", "配送太拖沓，让人着急", "服务很不耐烦，沟通困难"],
        1: ["配送时间一般般", "送餐速度正常", "配送服务没什么特别", "还可以，按平时时间送到", "配送算准时"],
    },
    "营养": {
        2: ["荤素搭配合理，营养比较均衡", "清淡又健康，搭配丰富", "营养搭配很好，吃着放心", "少油少盐，健康又美味", "菜品种类多，营养很全面"],
        0: ["搭配太单一，不够营养均衡", "又油又咸，一点也不健康", "全是肉，没有蔬菜", "太甜太腻，营养不均衡", "菜式单调，营养不够"],
        1: ["营养搭配一般", "荤素都有，普通水平", "说不清营养怎么样，正常吧", "搭配还行，没特别感觉", "菜品比较常规"],
    },
    "包装": {
        2: ["包装干净严实，没有洒漏", "包装很整洁，看着就放心", "餐盒结实，汤汁没有洒", "包装细致，干净卫生", "包装很好，保温也不错"],
        0: ["包装破了，汤洒了一地", "餐盒破损，弄得到处都是", "包装不严实，洒出来了", "包装太简陋，不干净", "盖子没盖好，洒了一半"],
        1: ["包装普通，能用", "包装还行，正常水平", "餐盒一般般", "包装没什么特别", "包装中规中矩"],
    },
}
POS_WORDS = ["很好", "不错", "喜欢", "满意", "放心", "干净", "很足", "够吃", "均衡", "健康", "热乎", "新鲜", "很快", "周到", "热情", "美味", "性价比", "丰富", "合适", "刚好", "准时", "还行"]
NEG_WORDS = ["太咸", "太淡", "油腻", "反胃", "难吃", "吃不饱", "太少", "太慢", "很久", "很差", "凉了", "不新鲜", "不健康", "单调", "太甜", "破损", "洒了", "不干净", "不划算", "缩水", "难以接受", "不舒服"]
THEME_KEYWORDS = {
    "口味": ["口味", "味道", "咸", "淡", "油", "腻", "香", "调味", "口感", "甜", "辣"],
    "分量": ["分量", "份量", "量", "够吃", "吃饱", "吃不饱", "够大", "少", "多", "实在"],
    "温度": ["温度", "热乎", "热腾腾", "温热", "凉", "冷", "热", "新鲜"],
    "配送": ["送餐", "配送", "送到", "送得", "准时", "及时", "服务态度", "服务", "等"],
    "营养": ["营养", "均衡", "健康", "荤素", "搭配", "少油少盐", "全面", "清淡"],
    "包装": ["包装", "餐盒", "洒", "漏", "破损", "保温", "盖子"],
}
TOPIC_TERMS = sorted({
    "口味", "味道", "太咸", "偏咸", "太淡", "油", "油腻", "香", "调味", "口感", "太甜", "太辣",
    "分量", "份量", "够吃", "吃饱", "吃不饱", "够大", "不够吃", "不多", "不少", "太少", "很足",
    "温度", "热乎", "热腾腾", "温热", "凉了", "冷了", "热", "新鲜", "温度刚好",
    "送餐", "配送", "送到", "准时", "及时", "服务态度", "服务", "等了", "太慢", "很快", "速度",
    "营养", "均衡", "健康", "荤素", "搭配", "少油少盐", "清淡", "全面", "单一", "丰富", "蔬菜",
    "包装", "餐盒", "洒", "漏", "破损", "保温", "盖子", "干净", "整洁", "严实",
}, key=len, reverse=True)


def domain_topic_tokens(text: str) -> list[str]:
    """Curated domain vocabulary keeps NMF topics readable without a segmentation model."""
    return [term for term in TOPIC_TERMS if term in text]


def make_review_dataset() -> list[dict]:
    rng = random.Random(SEED)
    prefixes = ["", "这次", "今天的", "送来的", "这次点的", "整体感觉"]
    suffixes = {0: ["，挺失望的", "，下次不想点了", "，希望改进"], 2: ["，很满意", "，下次还会来", "，值得推荐"]}
    rows: list[dict] = []
    for theme, groups in ASPECT_TEMPLATES.items():
        for label, texts in groups.items():
            # Generate a balanced synthetic corpus (60 per class per theme).
            for i in range(60):
                text = rng.choice(texts)
                if label != 1:
                    prefix = rng.choice(prefixes)
                    suffix = rng.choice(suffixes[label]) if rng.random() < 0.35 else ""
                    text = f"{prefix}{text}{suffix}"
                else:
                    text = text if rng.random() > 0.1 else f"感觉{text}"
                rows.append({"text": text, "label": LABELS[label], "theme": theme, "labelId": label})
    rng.shuffle(rows)
    return rows


def rule_sentiment(text: str) -> str:
    pos = sum(1 for word in POS_WORDS if word in text)
    neg = sum(1 for word in NEG_WORDS if word in text)
    if neg > pos:
        return "NEGATIVE"
    if pos > 0:
        return "POSITIVE"
    return "NEUTRAL"


def class_metrics(y_true: list[str], y_pred: list[str]) -> dict:
    p, r, f, _ = precision_recall_fscore_support(y_true, y_pred, labels=LABELS, average="macro", zero_division=0)
    per_p, per_r, per_f, support = precision_recall_fscore_support(y_true, y_pred, labels=LABELS, average=None, zero_division=0)
    return {
        "accuracy": pct(accuracy_score(y_true, y_pred)),
        "precisionMacro": pct(p), "recallMacro": pct(r), "f1Macro": pct(f),
        "perClass": {
            label: {"precision": pct(per_p[i]), "recall": pct(per_r[i]), "f1": pct(per_f[i]), "support": int(support[i])}
            for i, label in enumerate(LABELS)
        },
        "negativeRecall": pct(per_r[0]),
    }


def train_sentiment() -> dict:
    rows = make_review_dataset()
    # Version the small demo corpus so the report can show exactly what was used.
    DATA.mkdir(exist_ok=True)
    with (DATA / "synthetic_reviews.csv").open("w", encoding="utf-8-sig", newline="") as fh:
        import csv
        writer = csv.DictWriter(fh, fieldnames=["text", "label", "theme"])
        writer.writeheader()
        writer.writerows([{k: x[k] for k in ("text", "label", "theme")} for x in rows])
    rng = random.Random(SEED)
    indices = list(range(len(rows)))
    rng.shuffle(indices)
    test_idx = set(indices[: max(1, round(len(indices) * 0.2))])
    train_rows = [x for i, x in enumerate(rows) if i not in test_idx]
    test_rows = [x for i, x in enumerate(rows) if i in test_idx]
    x_train = [x["text"] for x in train_rows]
    y_train = [x["label"] for x in train_rows]
    x_test = [x["text"] for x in test_rows]
    y_test = [x["label"] for x in test_rows]
    # No jieba/network dependency: character 2-4 grams work well for short Chinese feedback and need no dictionary.
    pipeline = Pipeline([
        ("tfidf", TfidfVectorizer(analyzer="char", ngram_range=(2, 4), min_df=2, max_features=5000, sublinear_tf=True)),
        ("clf", LogisticRegression(max_iter=2000, C=4.0, class_weight="balanced", random_state=SEED)),
    ])
    pipeline.fit(x_train, y_train)
    ml_pred = pipeline.predict(x_test)
    rule_pred = [rule_sentiment(x) for x in x_test]
    ml_metrics = class_metrics(y_test, ml_pred)
    rule_metrics = class_metrics(y_test, rule_pred)

    # NMF is unsupervised topic extraction; the labels below are manually mapped from top words.
    topic_vectorizer = TfidfVectorizer(analyzer=domain_topic_tokens, sublinear_tf=True)
    topic_matrix = topic_vectorizer.fit_transform([x["text"] for x in rows])
    nmf = NMF(n_components=len(THEME_KEYWORDS), init="nndsvda", random_state=SEED, max_iter=500)
    nmf.fit(topic_matrix)
    terms = topic_vectorizer.get_feature_names_out()
    topics = []
    for idx, comp in enumerate(nmf.components_):
        top = [terms[i] for i in comp.argsort()[-10:][::-1]]
        joined = " ".join(top)
        label = next(
            (theme for theme in THEME_KEYWORDS if any(k in top[0] or top[0] in k for k in THEME_KEYWORDS[theme])),
            max(THEME_KEYWORDS, key=lambda theme: sum(1 for k in THEME_KEYWORDS[theme] if k in joined)),
        )
        topics.append({"topicId": idx, "label": label, "topTerms": top})
    joblib.dump({
        "pipeline": pipeline,
        "topicVectorizer": topic_vectorizer,
        "topicTerms": topics,
        "nmf": nmf,
        "labels": LABELS,
        "labelZh": LABEL_ZH,
        "trainedAt": date.today().isoformat(),
    }, MODELS / "sentiment_model.joblib")
    return {
        "type": "text_classification",
        "task": "满意度文字情绪三分类（负面/中性/正面）+ NMF主题关键词",
        "model": "TF-IDF(char 2-4gram) + LogisticRegression; NMF 6 topics",
        "labelRule": "合成演示文本；真实星级弱标签仅作口径参考。真实库2条评价均无文字反馈，无法训练。",
        "sampleCount": len(rows), "trainCount": len(train_rows), "testCount": len(test_rows),
        "classDistribution": dict(Counter(x["label"] for x in rows)),
        "metrics": {"model": ml_metrics, "ruleBaseline": rule_metrics},
        "topics": topics,
        "limitations": ["合成文本模板较规整，指标不代表真实评价效果。", "主题标签由主题词人工映射；未见明显关键词时主题为空。", "未使用jieba（离线安装下载超时），改用中文1-2/2-4字符n-gram。"],
    }


# ---------------------------------------------------------------------------
# 2. Demand forecasting (Ridge regression vs moving-average rule baseline)
# ---------------------------------------------------------------------------
DEMAND_FEATURES = [
    "dayIndex", "isSpecial", "isWeekend", "mealBreakfast", "mealDinner",
    "specialXBreakfast", "specialXDinner", "dayXSpecial",
    "dowMon", "dowTue", "dowWed", "dowThu", "dowFri", "dowSat",
]
FEATURE_ZH = {
    "dayIndex": "长期趋势", "isSpecial": "特殊人群", "isWeekend": "周末",
    "mealBreakfast": "早餐", "mealDinner": "晚餐", "specialXBreakfast": "特殊人群×早餐",
    "specialXDinner": "特殊人群×晚餐", "dayXSpecial": "特殊人群增长趋势", "dowMon": "星期一",
    "dowTue": "星期二", "dowWed": "星期三", "dowThu": "星期四", "dowFri": "星期五", "dowSat": "星期六",
}


def demand_vector(day_index: int, d: date, meal: str, special: int) -> list[float]:
    # Sunday is the reference day for dow indicators; Lunch is the reference meal.
    dow = d.weekday()  # Monday=0..Sunday=6
    return [
        float(day_index), float(special), float(d.weekday() >= 5),
        float(meal == "BREAKFAST"), float(meal == "DINNER"),
        float(special and meal == "BREAKFAST"), float(special and meal == "DINNER"),
        float(day_index * special),
        float(dow == 0), float(dow == 1), float(dow == 2), float(dow == 3), float(dow == 4), float(dow == 5),
    ]


def make_demand_dataset() -> tuple[list[dict], list[dict]]:
    rng = random.Random(SEED)
    start = date(2025, 12, 29)
    rows: list[dict] = []
    for day_index in range(365):
        d = start + timedelta(days=day_index)
        weekday_factor = {0: 1.05, 1: 1.04, 2: 1.02, 3: 1.01, 4: 1.0, 5: 0.76, 6: 0.83}[d.weekday()]
        for special in (0, 1):
            growth = (1.0 + 0.00045 * day_index) if special == 0 else (1.0 + 0.00095 * day_index)
            base = {0: {"BREAKFAST": 30.0, "LUNCH": 86.0, "DINNER": 50.0},
                    1: {"BREAKFAST": 13.0, "LUNCH": 40.0, "DINNER": 22.0}}[special]
            meal_weekend = {"BREAKFAST": 0.90, "LUNCH": 1.0, "DINNER": 0.95}
            for meal in MEALS:
                expected = base[meal] * growth * weekday_factor * (meal_weekend[meal] if d.weekday() >= 5 else 1.0)
                noise = rng.gauss(0, max(1.4, expected * 0.055))
                y = max(0, int(round(expected + noise)))
                rows.append({
                    "date": d.isoformat(), "dayIndex": day_index, "mealType": meal, "special": special,
                    "portions": y, "features": demand_vector(day_index, d, meal, special),
                })
    return rows, [{"date": x["date"], "mealType": x["mealType"], "special": x["special"], "portions": x["portions"]} for x in rows]


def regression_metrics(y_true: list[float], y_pred: list[float]) -> dict:
    yt = np.asarray(y_true, dtype=float)
    yp = np.asarray(y_pred, dtype=float)
    return {"mae": pct(np.mean(np.abs(yt - yp))), "rmse": pct(math.sqrt(np.mean((yt - yp) ** 2)))}


def train_demand() -> dict:
    rows, export_rows = make_demand_dataset()
    DATA.mkdir(exist_ok=True)
    with (DATA / "synthetic_demand_history.csv").open("w", encoding="utf-8-sig", newline="") as fh:
        import csv
        writer = csv.DictWriter(fh, fieldnames=["date", "mealType", "special", "portions"])
        writer.writeheader()
        writer.writerows(export_rows)
    # Time split: last 28 days held out. Baseline sees the actual previous 7 days for each series.
    cut_day = 365 - 28
    train_rows = [x for x in rows if x["dayIndex"] < cut_day]
    test_rows = [x for x in rows if x["dayIndex"] >= cut_day]
    x_train = np.asarray([x["features"] for x in train_rows], dtype=float)
    y_train = np.asarray([x["portions"] for x in train_rows], dtype=float)
    model = Pipeline([
        ("scale", StandardScaler()),
        ("ridge", Ridge(alpha=0.6, random_state=SEED)),
    ])
    model.fit(x_train, y_train)
    x_test = np.asarray([x["features"] for x in test_rows], dtype=float)
    y_test = np.asarray([x["portions"] for x in test_rows], dtype=float)
    ml_pred = model.predict(x_test)
    y_pred_rule = []
    for row in test_rows:
        history = [x["portions"] for x in rows if x["special"] == row["special"] and x["mealType"] == row["mealType"]
                   and cut_day - 7 <= x["dayIndex"] <= cut_day - 1]
        y_pred_rule.append(float(np.mean(history)))
    overall = {"model": regression_metrics(y_test.tolist(), ml_pred.tolist()), "ruleBaseline": regression_metrics(y_test.tolist(), y_pred_rule)}
    by_group = {}
    for special in (0, 1):
        idx = [i for i, x in enumerate(test_rows) if x["special"] == special]
        by_group["special" if special else "normal"] = {
            "model": regression_metrics(y_test[idx].tolist(), [float(ml_pred[i]) for i in idx]),
            "ruleBaseline": regression_metrics(y_test[idx].tolist(), [y_pred_rule[i] for i in idx]),
        }
    ridge = model.named_steps["ridge"]
    importance = []
    for name, coef in zip(DEMAND_FEATURES, ridge.coef_):
        importance.append({"feature": name, "label": FEATURE_ZH[name], "coefficient": round(float(coef), 3), "direction": "正向" if coef > 0 else "负向"})
    importance.sort(key=lambda x: abs(x["coefficient"]), reverse=True)
    joblib.dump({
        "model": model, "features": DEMAND_FEATURES, "lastDate": "2026-12-28", "lastDayIndex": 364,
        "featureImportance": importance, "metrics": overall,
        "trainedAt": date.today().isoformat(),
    }, MODELS / "demand_model.joblib")
    return {
        "type": "regression",
        "task": "未来7天、每天、每餐次、普通/特殊人群的订餐份数",
        "model": "Ridge Regression (StandardScaler)",
        "labelRule": "固定种子合成历史订单；真实订单仅14条且仅5个日期，不足以做时间序列训练。",
        "sampleCount": len(rows), "trainCount": len(train_rows), "testCount": len(test_rows),
        "split": "按日期时间切分：最后28天为测试集，不随机打乱",
        "metrics": {"model": overall["model"], "ruleBaseline": overall["ruleBaseline"], "byGroup": by_group},
        "featureImportance": importance[:6],
        "limitations": ["预测为合成演示数据上的效果，不代表真实食堂预测精度。", "未包含天气、节假日、价格、营销活动和真实备餐产能；上线前需用更长的真实历史重训。"],
    }


# ---------------------------------------------------------------------------
# 3. Rule-constrained dish-combination ranking
# ---------------------------------------------------------------------------
REC_FEATURES = [
    "kcalDeviationRatio", "costRatio", "protein", "fat", "sodium", "fiber",
    "stapleCount", "vegCount", "meatCount", "soupCount", "variety", "dishCount",
]
REC_FEATURE_ZH = {
    "kcalDeviationRatio": "热量偏离目标", "costRatio": "预算占用", "protein": "蛋白质",
    "fat": "脂肪", "sodium": "钠", "fiber": "膳食纤维", "vegCount": "素菜数量",
    "stapleCount": "主食数量", "meatCount": "荤菜数量", "soupCount": "汤品数量",
    "variety": "菜品类别多样性", "dishCount": "菜品数量",
}


def split_tokens(value: str | None) -> list[str]:
    import re
    return [x for x in re.split(r"[\s,，、;；]+", value or "") if x]


def conflict_reason(dish: dict, tag: dict) -> list[str]:
    forbidden = split_tokens(tag.get("forbiddenIngredients", ""))
    haystack = f"{dish.get('ingredients','')},{dish.get('tabooTags','')}"
    return [term for term in forbidden if term in haystack]


# 健康标签可配置的菜谱总营养上下限；API字段、数据库列和界面单位保持一致。
REC_NUTRIENT_BOUNDS = [
    ("protein", "蛋白质", "g", "minProtein", "maxProtein"),
    ("fat", "脂肪", "g", "minFat", "maxFat"),
    ("carb", "碳水化合物", "g", "minCarb", "maxCarb"),
    ("sodium", "钠", "mg", "minSodium", "maxSodium"),
    ("fiber", "膳食纤维", "g", "minFiber", "maxFiber"),
]


def combo_hard_ok(combo: tuple[dict, ...], tag: dict) -> bool:
    """硬性约束：无禁忌、总热量/总营养在标签范围、成本不超预算与30元上限；不限制荤素/汤品搭配。"""
    if any(conflict_reason(d, tag) for d in combo):
        return False
    kcal = sum(float(d["nutrition"]["kcal"]) for d in combo)
    cost = sum(float(d["unitCost"]) for d in combo)
    effective_max_cost = min(float(tag["maxCost"]), 30.0)
    if not (float(tag["minKcal"]) <= kcal <= float(tag["maxKcal"]) and cost <= effective_max_cost):
        return False
    for nutrient, _, _, min_key, max_key in REC_NUTRIENT_BOUNDS:
        lower, upper = tag.get(min_key), tag.get(max_key)
        if lower is None and upper is None:
            continue
        values = [d.get("nutrition", {}).get(nutrient) for d in combo]
        if any(v is None for v in values):
            return False
        total = sum(float(v) for v in values)
        if lower is not None and total < float(lower) - 1e-9:
            return False
        if upper is not None and total > float(upper) + 1e-9:
            return False
    return True


def combo_features(combo: tuple[dict, ...], tag: dict) -> list[float]:
    nutrition = [d["nutrition"] for d in combo]
    kcal = sum(float(n["kcal"]) for n in nutrition)
    cost = sum(float(d["unitCost"]) for d in combo)
    target = (float(tag["minKcal"]) + float(tag["maxKcal"])) / 2.0
    cats = [d["category"] for d in combo]
    return [
        abs(kcal - target) / target,
        cost / max(min(float(tag["maxCost"]), 30.0), 0.01),
        sum(float(n["protein"]) for n in nutrition),
        sum(float(n["fat"]) for n in nutrition),
        sum(float(n["sodium"]) for n in nutrition),
        sum(float(n["fiber"]) for n in nutrition),
        float(cats.count("主食")),
        float(cats.count("素菜")),
        float(cats.count("荤菜")),
        float(cats.count("汤品")),
        float(len(set(cats))),
        float(len(combo)),
    ]


def rank_metrics(rows: list[dict], k: int = 10) -> dict:
    """Average P@K / R@K / F1@K over the enlarged legal pool.

    K=10 is intentional: the legal pool now contains thousands of combinations,
    so a top-3 cut would round recall to zero and say little about ranking.
    """
    ps, rs, fs = [], [], []
    for tag_id in sorted({r["tagId"] for r in rows}):
        group = [r for r in rows if r["tagId"] == tag_id and r["split"] == "test"]
        if not group:
            continue
        positives = sum(r["label"] for r in group)
        if positives == 0:
            continue
        top = sorted(group, key=lambda r: r["score"], reverse=True)[:k]
        hits = sum(r["label"] for r in top)
        p = hits / max(1, len(top))
        r = hits / positives
        f = 2 * p * r / (p + r) if p + r else 0
        ps.append(p); rs.append(r); fs.append(f)
    return {"k": k, "precisionAtK": pct(np.mean(ps)), "recallAtK": pct(np.mean(rs)), "f1AtK": pct(np.mean(fs)), "groups": len(ps)}


def train_recommend() -> dict:
    catalog = json.loads((DATA / "catalog.json").read_text(encoding="utf-8"))
    tags, dishes = catalog["healthTags"], catalog["dishes"]
    rng = np.random.default_rng(SEED)
    rows: list[dict] = []
    for ti, tag in enumerate(tags):
        for size in (3, 4):
            for combo in combinations(dishes, size):
                cats = [d["category"] for d in combo]
                # 硬约束只保留安全/营养/预算；结构搭配改成下面的软偏好，不强制每份有汤或固定荤素。
                if not combo_hard_ok(combo, tag):
                    continue
                feats = combo_features(combo, tag)
                # Hidden synthetic preference heuristic + random taste noise. Not used as inference features.
                (kcal_dev, cost_ratio, protein, fat, sodium, fiber,
                 staples, vegs, meats, soups, variety, count) = feats
                utility = (1.8 - 2.6 * kcal_dev - 1.3 * cost_ratio + 0.045 * protein + 0.22 * fiber
                           - 0.02 * fat - 0.003 * sodium
                           + (0.95 if staples > 0 else 0.0)
                           + (0.75 if soups > 0 else 0.0)
                           + 0.38 * min(vegs, 1) + 0.08 * max(vegs - 1, 0)
                           + 0.22 * min(meats, 1) + 0.05 * max(meats - 1, 0)
                           + 0.32 * variety - 0.06 * abs(count - 4))
                rows.append({
                    "tagId": int(tag["id"]), "tagCode": tag["tagCode"], "combo": [int(d["id"]) for d in combo],
                    "features": feats, "utility": float(utility), "noise": float(rng.normal(0, 0.3)),
                })
    # Synthesize noisy acceptance labels within each tag around its median utility.
    for tag in tags:
        group = [r for r in rows if r["tagId"] == int(tag["id"])]
        if not group:
            # 当前标签的阈值可能过严，没有任何 3/4 菜组合满足硬规则。
            # 保留该标签的零计数与说明，不参与模型训练和排序指标平均。
            continue
        median = float(np.median([r["utility"] + r["noise"] for r in group]))
        for row in group:
            row["label"] = int(row["utility"] + row["noise"] >= median)
            key = ",".join(map(str, row["combo"]))
            row["split"] = "test" if int(hashlib.sha1(key.encode()).hexdigest()[:8], 16) % 5 == 0 else "train"
    # Fill rule baseline score and make rows JSON-serializable later.
    for row in rows:
        row["ruleScore"] = -row["features"][0] - 0.001 * row["features"][1]  # closest kcal target first
    train_rows = [r for r in rows if r["split"] == "train"]
    test_rows = [r for r in rows if r["split"] == "test"]
    x_train = np.asarray([r["features"] for r in train_rows], dtype=float)
    y_train = np.asarray([r["label"] for r in train_rows], dtype=int)
    model = Pipeline([
        ("scale", StandardScaler()),
        ("clf", LogisticRegression(max_iter=2000, C=0.8, random_state=SEED)),
    ])
    model.fit(x_train, y_train)
    x_test = np.asarray([r["features"] for r in test_rows], dtype=float)
    proba = model.predict_proba(x_test)[:, 1]
    for row, prob in zip(test_rows, proba):
        row["score"] = float(prob)
        row["ruleScore"] = float(row["ruleScore"])
    for row in rows:
        if row["split"] == "train":
            row["score"] = float(model.predict_proba(np.asarray([row["features"]], dtype=float))[0, 1])
    ml_rank = rank_metrics(test_rows)
    rule_rank_rows = [{**r, "score": r["ruleScore"]} for r in test_rows]
    rule_rank = rank_metrics(rule_rank_rows)
    labels = np.asarray([r["label"] for r in test_rows], dtype=int)
    preds = (proba >= 0.5).astype(int)
    p, r, f, _ = precision_recall_fscore_support(labels, preds, average="binary", zero_division=0)
    coef = model.named_steps["clf"].coef_[0]
    coefficients = [{"feature": name, "label": REC_FEATURE_ZH[name], "coefficient": round(float(c), 3), "direction": "正向" if c > 0 else "负向"}
                    for name, c in zip(REC_FEATURES, coef)]
    coefficients.sort(key=lambda x: abs(x["coefficient"]), reverse=True)
    per_tag = Counter(r["tagId"] for r in rows)
    legal_counts = {str(int(tag["id"])): int(per_tag.get(int(tag["id"]), 0)) for tag in tags}
    zero_legal_tags = [tag["tagCode"] for tag in tags if legal_counts[str(int(tag["id"]))] == 0]
    joblib.dump({
        "model": model, "features": REC_FEATURES, "coefficients": coefficients,
        "trainedAt": date.today().isoformat(), "catalog": catalog,
    }, MODELS / "recommend_model.joblib")
    return {
        "type": "ranking",
        "task": "规则过滤后的合规菜品组合排序",
        "model": "LogisticRegression (StandardScaler)",
        "labelRule": "固定种子合成接受标签（由热量、成本、营养、搭配启发式加噪生成，仅用于演示排序流程）",
        "sampleCount": len(rows), "trainCount": len(train_rows), "testCount": len(test_rows),
        "split": "按菜品组合分组，20%组合留出测试，避免同一组合跨标签泄漏",
        "legalComboCountByTag": legal_counts,
        "zeroLegalComboTags": zero_legal_tags,
        "metrics": {
            "ranking": {"model": ml_rank, "ruleBaseline": rule_rank},
            "classificationAt05": {"accuracy": pct(accuracy_score(labels, preds)), "precision": pct(p), "recall": pct(r), "f1": pct(f)},
        },
        "coefficients": coefficients,
        "hardConstraints": ["健康标签启用且非测试标签", "菜品启用且排除名称含测试的菜品", "不含健康标签禁忌食材/禁忌标签", "总热量在标签范围", "总蛋白质/脂肪/碳水/钠/膳食纤维满足标签配置的上下限（留空不限）", "总成本不超过标签预算且不超过单餐30元上限", "每份组合由3或4道不同菜品组成"],
        "softPreference": "主食/汤品为软偏好，素菜与荤菜数量灵活：合成效用对“有主食”“有汤品”加分，但两者都不是硬性门槛。",
        "limitations": ["真实历史订单不足且无显式推荐曝光/反馈，排序模型只在合成偏好标签上验证。", "推荐仅对合规组合做排序，硬约束由规则层保证；不能自动发布或替代营养师。", "规则基线为热量偏差为主的简单排序，并非完整求解器内部流程的复刻。", "结构偏好来自人工设定的合成标签，不代表居民真实口味或营养疗效。", "部分标签在当前总营养阈值下可能没有合法的 3/4 菜组合；零候选标签不参与排序指标平均，需营养师调整阈值或改用人工作选。"],
    }


def main() -> None:
    MODELS.mkdir(exist_ok=True)
    DATA.mkdir(exist_ok=True)
    real = json.loads((DATA / "real_snapshot.json").read_text(encoding="utf-8"))
    metrics = {
        "version": "1.1.0", "trainedAt": date.today().isoformat(), "randomSeed": SEED,
        "dataSource": {
            "realSnapshot": real["tableCounts"], "realOrders": real["orders"],
            "realReviews": {"byScore": real["reviews"]["byScore"], "withTextCount": real["reviews"]["withTextCount"]},
            "trainingData": "仅合成演示数据；真实库只读用于统计与真实菜品/健康标签目录。",
            "sufficient": real["dataSufficiency"],
        },
        "sentiment": train_sentiment(),
        "demand": train_demand(),
        "recommendation": train_recommend(),
    }
    (MODELS / "metrics.json").write_text(json.dumps(metrics, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({
        "sentiment": metrics["sentiment"]["metrics"],
        "demand": metrics["demand"]["metrics"],
        "recommendation": metrics["recommendation"]["metrics"],
        "legalCombos": metrics["recommendation"]["legalComboCountByTag"],
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
