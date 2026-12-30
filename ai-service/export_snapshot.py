"""Read-only export of real canteen data used for data audit and AI inference.

Run from this directory:
    python export_snapshot.py

The script only runs SELECT statements through the local MySQL client. It
stores aggregate statistics and the enabled health-tag / dish catalogue; it
does not write resident names, phone numbers or addresses to the snapshot.
"""
from __future__ import annotations

import json
import os
import shutil
import subprocess
from datetime import datetime
from pathlib import Path

HERE = Path(__file__).resolve().parent
DATA_DIR = HERE / "data"
MYSQL = shutil.which("mysql") or r"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"


def query_json(sql: str) -> list[dict]:
    cmd = [
        MYSQL,
        "-h", os.getenv("CANTEEN_DB_HOST", "127.0.0.1"),
        "-P", os.getenv("CANTEEN_DB_PORT", "3306"),
        "-u", os.getenv("CANTEEN_DB_USER", "root"),
        f"-p{os.getenv('CANTEEN_DB_PASSWORD', 'root123456')}",
        "--default-character-set=utf8mb4",
        "--batch", "--raw", "--skip-column-names",
        "--database", os.getenv("CANTEEN_DB_NAME", "canteen_diet"),
        "-e", sql,
    ]
    result = subprocess.run(cmd, capture_output=True, timeout=30)
    if result.returncode != 0:
        raise RuntimeError(result.stderr.decode("utf-8", errors="replace"))
    text = result.stdout.decode("utf-8")
    return [json.loads(line) for line in text.splitlines() if line.strip()]


def main() -> None:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    tables = [
        "resident", "health_tag", "dish", "nutrition", "recipe",
        "canteen_order", "audit_log", "canteen_user", "account_apply",
        "meal_review", "meal_review_followup",
    ]
    counts = {name: query_json(f"SELECT JSON_OBJECT('n', COUNT(*)) FROM `{name}`")[0]["n"] for name in tables}

    orders = query_json("""
        SELECT JSON_OBJECT(
               'total', COUNT(*),
               'minDate', COALESCE(DATE_FORMAT(MIN(meal_date), '%Y-%m-%d'), ''),
               'maxDate', COALESCE(DATE_FORMAT(MAX(meal_date), '%Y-%m-%d'), ''))
        FROM canteen_order
    """)[0]
    by_status = query_json("SELECT JSON_OBJECT('k',status,'n',COUNT(*)) FROM canteen_order GROUP BY status ORDER BY status")
    by_meal = query_json("SELECT JSON_OBJECT('k',meal_type,'n',COUNT(*),'portions',COALESCE(SUM(quantity),0)) FROM canteen_order GROUP BY meal_type ORDER BY meal_type")
    by_population = query_json("""
        SELECT JSON_OBJECT('group',g,'orders',orders,'portions',portions) FROM (
          SELECT COALESCE(r.special_population, 0) AS g, COUNT(*) AS orders, COALESCE(SUM(o.quantity),0) AS portions
          FROM canteen_order o LEFT JOIN resident r ON r.id = o.resident_id
          GROUP BY COALESCE(r.special_population, 0)
        ) AS grouped ORDER BY g
    """)
    reviews_by_score = query_json("SELECT JSON_OBJECT('score',overall_score,'n',COUNT(*),'withText',SUM(CASE WHEN CHAR_LENGTH(TRIM(COALESCE(feedback,'')))>0 THEN 1 ELSE 0 END)) FROM meal_review GROUP BY overall_score ORDER BY overall_score")
    negative = query_json("SELECT JSON_OBJECT('total',COUNT(*),'pending',SUM(handling_status='PENDING')) FROM meal_review WHERE negative=1")[0]
    review_texts = query_json("""
        SELECT JSON_OBJECT('id',id,'overallScore',overall_score,'text',feedback,'tagCodes',tag_codes)
        FROM meal_review WHERE CHAR_LENGTH(TRIM(COALESCE(feedback,'')))>0 ORDER BY id
    """)

    tags = query_json("""
        SELECT JSON_OBJECT('id',id,'tagCode',tag_code,'tagName',tag_name,
               'minKcal',CAST(min_kcal AS DECIMAL(10,2)),'maxKcal',CAST(max_kcal AS DECIMAL(10,2)),
               'minProtein',CAST(min_protein AS DECIMAL(10,2)),'maxProtein',CAST(max_protein AS DECIMAL(10,2)),
               'minFat',CAST(min_fat AS DECIMAL(10,2)),'maxFat',CAST(max_fat AS DECIMAL(10,2)),
               'minCarb',CAST(min_carb AS DECIMAL(10,2)),'maxCarb',CAST(max_carb AS DECIMAL(10,2)),
               'minSodium',CAST(min_sodium AS DECIMAL(10,2)),'maxSodium',CAST(max_sodium AS DECIMAL(10,2)),
               'minFiber',CAST(min_fiber AS DECIMAL(10,2)),'maxFiber',CAST(max_fiber AS DECIMAL(10,2)),
               'forbiddenIngredients',forbidden_ingredients,'maxCost',CAST(max_cost AS DECIMAL(10,2)),
               'needNutritionistConfirm',need_nutritionist_confirm)
        FROM health_tag WHERE status=1 AND tag_code NOT LIKE '%TEST%' ORDER BY id
    """)
    dishes = query_json("""
        SELECT JSON_OBJECT('id',id,'dishName',dish_name,'category',category,'ingredients',ingredients,
               'tabooTags',taboo_tags,'unitCost',CAST(unit_cost AS DECIMAL(10,2)),'capacityLimit',capacity_limit)
        FROM dish WHERE status=1 AND dish_name NOT LIKE '%测试%' ORDER BY id
    """)
    nutrients = query_json("""
        SELECT JSON_OBJECT('dishId',dish_id,'kcal',CAST(kcal AS DECIMAL(10,2)),
               'protein',CAST(protein AS DECIMAL(10,2)),'fat',CAST(fat AS DECIMAL(10,2)),
               'carb',CAST(carb AS DECIMAL(10,2)),'sodium',CAST(sodium AS DECIMAL(10,2)),
               'fiber',CAST(fiber AS DECIMAL(10,2)))
        FROM nutrition ORDER BY dish_id
    """)
    nutrition_by_dish = {str(row["dishId"]): row for row in nutrients}
    for dish in dishes:
        dish["nutrition"] = nutrition_by_dish.get(str(dish["id"]))

    snapshot = {
        "generatedAt": datetime.now().isoformat(timespec="seconds"),
        "source": "local MySQL canteen_diet (SELECT only)",
        "tableCounts": counts,
        "orders": {
            **orders, "byStatus": {x["k"]: x["n"] for x in by_status},
            "byMeal": {x["k"]: {"orders": x["n"], "portions": int(x["portions"])} for x in by_meal},
            "byPopulation": [{"specialPopulation": int(x["group"]), "orders": x["orders"], "portions": int(x["portions"])} for x in by_population],
        },
        "reviews": {
            "byScore": [{"score": x["score"], "count": x["n"], "withText": int(x["withText"] or 0)} for x in reviews_by_score],
            "negative": {"total": int(negative["total"] or 0), "pending": int(negative["pending"] or 0)},
            "withTextCount": len(review_texts),
            "anonymizedTexts": [{"id": x["id"], "overallScore": x["overallScore"], "text": x["text"], "tagCodes": x["tagCodes"]} for x in review_texts],
        },
        "catalogCounts": {"enabledHealthTags": len(tags), "enabledDishes": len(dishes), "nutrients": len(nutrients)},
        "dataSufficiency": {
            "ordersUsableForTimeSeries": len([x for x in by_status if x["n"]]) > 0 and orders["total"] >= 300 and (datetime.strptime(orders["maxDate"], "%Y-%m-%d") - datetime.strptime(orders["minDate"], "%Y-%m-%d")).days >= 60,
            "textReviewsUsableForTraining": len(review_texts) >= 100,
            "note": "真实数据不足时仅使用固定随机种子合成演示数据，并在界面与报告中明确标注。",
        },
    }
    (DATA_DIR / "real_snapshot.json").write_text(json.dumps(snapshot, ensure_ascii=False, indent=2), encoding="utf-8")
    (DATA_DIR / "catalog.json").write_text(json.dumps({"healthTags": tags, "dishes": dishes}, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps({
        "tableCounts": counts,
        "orders": {k: orders[k] for k in ("total", "minDate", "maxDate")},
        "withTextReviews": len(review_texts),
        "enabledHealthTags": len(tags),
        "enabledDishes": len(dishes),
        "dataSufficiency": snapshot["dataSufficiency"],
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
