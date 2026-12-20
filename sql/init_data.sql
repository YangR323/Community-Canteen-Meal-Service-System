USE canteen_diet;

-- 健康标签
INSERT INTO health_tag (id, tag_code, tag_name, min_kcal, max_kcal, forbidden_ingredients, max_cost, need_nutritionist_confirm, remark)
VALUES
(1, 'NORMAL', '普通居民', 400, 800, '', 30.00, 0, '常规营养配餐'),
(2, 'HYPERTENSION', '高血压', 400, 700, '高盐,腌制品', 28.00, 1, '低盐低脂'),
(3, 'DIABETES', '糖尿病', 400, 650, '高糖,精制糖', 28.00, 1, '控糖低GI'),
(4, 'ELDERLY', '高龄老人', 350, 650, '坚硬,辛辣', 25.00, 1, '软烂易消化'),
(5, 'SPECIAL', '特殊人群', 450, 800, '海鲜,花生', 35.00, 1, '需营养师重点确认');

-- 居民档案
INSERT INTO resident (id, name, phone, org_name, health_tag_ids, taboo_foods, taste_pref, daily_budget, special_population)
VALUES
(1, '张大爷', '13800000001', '幸福社区', '2,4', '咸菜,辛辣', '清淡', 25.00, 1),
(2, '李大妈', '13800000002', '幸福社区', '3', '甜食', '少油少盐', 28.00, 1),
(3, '王先生', '13800000003', '和平社区', '1', '花生', '家常', 30.00, 0),
(4, '赵奶奶', '13800000004', '和平社区', '2,3,4', '海鲜,肥肉', '软烂清淡', 25.00, 1),
(5, '孙女士', '13800000005', '幸福社区', '5', '海鲜,花生,牛奶', '均衡', 35.00, 1);

-- 菜品
INSERT INTO dish (id, dish_name, category, ingredients, taboo_tags, unit_cost, capacity_limit, status)
VALUES
(1, '杂粮米饭', '主食', '糙米,小米,燕麦', '粗粮', 2.50, 1000, 1),
(2, '清蒸鲈鱼', '荤菜', '鲈鱼,姜丝', '海鲜', 12.00, 600, 1),
(3, '番茄炒蛋', '荤菜', '番茄,鸡蛋', '鸡蛋', 5.50, 800, 1),
(4, '清炒时蔬', '素菜', '青菜,胡萝卜', '', 3.50, 1000, 1),
(5, '冬瓜排骨汤', '汤品', '冬瓜,排骨', '猪肉', 7.00, 700, 1),
(6, '低盐豆腐羹', '素菜', '嫩豆腐,木耳', '豆制品', 4.00, 800, 1),
(7, '白灼虾仁', '荤菜', '虾仁,西兰花', '海鲜', 14.00, 500, 1),
(8, '小米南瓜粥', '主食', '小米,南瓜', '', 2.00, 1000, 1),
(9, '红烧肉', '荤菜', '五花肉,冰糖', '高糖,高盐,猪肉', 13.00, 500, 1),
(10, '凉拌黄瓜', '素菜', '黄瓜,蒜', '辛辣', 3.00, 900, 1);

-- 营养成分
INSERT INTO nutrition (dish_id, kcal, protein, fat, carb, sodium, fiber)
VALUES
(1, 220.00, 5.50, 1.20, 46.00, 10.00, 4.50),
(2, 180.00, 22.00, 7.50, 2.00, 180.00, 0.50),
(3, 160.00, 9.00, 10.00, 8.00, 120.00, 1.20),
(4, 80.00, 3.00, 4.00, 8.00, 90.00, 2.80),
(5, 210.00, 14.00, 12.00, 10.00, 260.00, 1.50),
(6, 110.00, 8.00, 4.50, 9.00, 150.00, 1.80),
(7, 150.00, 20.00, 5.00, 6.00, 200.00, 1.60),
(8, 190.00, 4.00, 1.00, 42.00, 15.00, 3.00),
(9, 320.00, 16.00, 26.00, 12.00, 480.00, 0.40),
(10, 60.00, 2.00, 3.00, 6.00, 100.00, 1.50);

-- 示例食谱
INSERT INTO recipe (id, recipe_name, week_no, meal_date, meal_type, target_tag_id, dish_ids, total_kcal, total_cost, status, confirm_by, confirm_opinion, confirm_time)
VALUES
(1, '普通居民营养午餐', '2026-W12', '2026-03-16', 'LUNCH', 1, '1,3,4,5', 670.00, 18.50, 'CONFIRMED', '营养师A', '搭配均衡，同意发布', NOW()),
(2, '高血压低盐午餐', '2026-W12', '2026-03-16', 'LUNCH', 2, '1,3,4,6', 570.00, 15.50, 'WAIT_CONFIRM', '', '', NULL),
(3, '糖尿病控糖午餐', '2026-W12', '2026-03-17', 'LUNCH', 3, '8,3,4,6', 540.00, 15.00, 'CONFIRMED', '营养师A', '控糖达标', NOW()),
(4, '高龄老人软食午餐', '2026-W12', '2026-03-17', 'LUNCH', 4, '8,3,4,6', 540.00, 15.00, 'CONFIRMED', '营养师B', '软烂易消化', NOW());

-- 示例订餐
INSERT INTO canteen_order (order_no, resident_id, recipe_id, meal_date, meal_type, quantity, amount, status, delivery_address, satisfaction, idempotent_key)
VALUES
('ORD202603160001', 1, 2, '2026-03-16', 'LUNCH', 1, 15.50, 'COMPLETED', '幸福社区1栋101', 5, 'demo-key-1'),
('ORD202603160002', 2, 3, '2026-03-17', 'LUNCH', 1, 15.00, 'DELIVERING', '幸福社区2栋202', 4, 'demo-key-2'),
('ORD202603170003', 3, 1, '2026-03-16', 'LUNCH', 1, 18.50, 'CREATED', '和平社区3栋303', NULL, 'demo-key-3'),
('ORD202603170004', 4, 4, '2026-03-17', 'LUNCH', 1, 15.00, 'COMPLETED', '和平社区4栋404', 5, 'demo-key-4');

-- 系统账号（密码均为 123456 的加盐哈希，登录时校验）
INSERT INTO canteen_user (username, password, role, role_name, real_name, status)
VALUES
('admin', 'b84c339aa4441fd4f1629d9d5f6e0dc2d0e8b1a1f7a7c4e1e0b4b8c7f2f1a3', 'ADMIN', '社区管理员', '管理员', 1),
('nutrition', 'b84c339aa4441fd4f1629d9d5f6e0dc2d0e8b1a1f7a7c4e1e0b4b8c7f2f1a3', 'NUTRITIONIST', '营养师', '营养师A', 1),
('kitchen', 'b84c339aa4441fd4f1629d9d5f6e0dc2d0e8b1a1f7a7c4e1e0b4b8c7f2f1a3', 'KITCHEN', '食堂厨师', '王师傅', 1),
('resident', 'b84c339aa4441fd4f1629d9d5f6e0dc2d0e8b1a1f7a7c4e1e0b4b8c7f2f1a3', 'RESIDENT', '居民', '张大爷', 1);