-- 健康标签：增加菜谱总营养成分上下限（每份所选菜品营养合计；NULL 表示不限制）
-- 在已有 canteen_diet 库上执行一次；新库直接使用 schema.sql 即可。
ALTER TABLE health_tag
  ADD COLUMN min_protein DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总蛋白质下限(g)，NULL不限' AFTER max_kcal,
  ADD COLUMN max_protein DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总蛋白质上限(g)，NULL不限' AFTER min_protein,
  ADD COLUMN min_fat DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总脂肪下限(g)，NULL不限' AFTER max_protein,
  ADD COLUMN max_fat DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总脂肪上限(g)，NULL不限' AFTER min_fat,
  ADD COLUMN min_carb DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总碳水下限(g)，NULL不限' AFTER max_fat,
  ADD COLUMN max_carb DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总碳水上限(g)，NULL不限' AFTER min_carb,
  ADD COLUMN min_sodium DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总钠下限(mg)，NULL不限' AFTER max_carb,
  ADD COLUMN max_sodium DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总钠上限(mg)，NULL不限' AFTER min_sodium,
  ADD COLUMN min_fiber DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总膳食纤维下限(g)，NULL不限' AFTER max_sodium,
  ADD COLUMN max_fiber DECIMAL(10,2) NULL DEFAULT NULL COMMENT '菜谱总膳食纤维上限(g)，NULL不限' AFTER min_fiber;
