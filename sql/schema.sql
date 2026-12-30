CREATE DATABASE IF NOT EXISTS canteen_diet
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE canteen_diet;

-- 1. 居民表
CREATE TABLE IF NOT EXISTS resident (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  name VARCHAR(50) NOT NULL COMMENT '姓名',
  phone VARCHAR(20) NOT NULL COMMENT '手机号',
  org_name VARCHAR(100) DEFAULT '幸福社区' COMMENT '所属社区/组织',
  health_tag_ids VARCHAR(255) DEFAULT '' COMMENT '健康标签ID集合，逗号分隔',
  taboo_foods VARCHAR(255) DEFAULT '' COMMENT '忌口食物/过敏原',
  taste_pref VARCHAR(100) DEFAULT '' COMMENT '口味偏好',
  daily_budget DECIMAL(10,2) DEFAULT 30.00 COMMENT '单餐预算上限',
  special_population TINYINT(1) DEFAULT 0 COMMENT '是否特殊人群 1是0否',
  status TINYINT(1) DEFAULT 1 COMMENT '状态 1启用0停用',
  version INT DEFAULT 0 COMMENT '乐观锁版本号',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_resident_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='居民健康档案表';

-- 2. 健康标签表
CREATE TABLE IF NOT EXISTS health_tag (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  tag_code VARCHAR(50) NOT NULL COMMENT '标签编码',
  tag_name VARCHAR(50) NOT NULL COMMENT '标签名称',
  min_kcal DECIMAL(10,2) DEFAULT 0 COMMENT '最低热量约束',
  max_kcal DECIMAL(10,2) DEFAULT 1000 COMMENT '最高热量约束',
  min_protein DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总蛋白质下限(g)，NULL不限',
  max_protein DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总蛋白质上限(g)，NULL不限',
  min_fat DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总脂肪下限(g)，NULL不限',
  max_fat DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总脂肪上限(g)，NULL不限',
  min_carb DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总碳水下限(g)，NULL不限',
  max_carb DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总碳水上限(g)，NULL不限',
  min_sodium DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总钠下限(mg)，NULL不限',
  max_sodium DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总钠上限(mg)，NULL不限',
  min_fiber DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总膳食纤维下限(g)，NULL不限',
  max_fiber DECIMAL(10,2) DEFAULT NULL COMMENT '菜谱总膳食纤维上限(g)，NULL不限',
  forbidden_ingredients VARCHAR(255) DEFAULT '' COMMENT '禁忌食材/成分',
  max_cost DECIMAL(10,2) DEFAULT 30.00 COMMENT '预算上限',
  need_nutritionist_confirm TINYINT(1) DEFAULT 0 COMMENT '是否需营养师确认',
  status TINYINT(1) DEFAULT 1 COMMENT '状态 1启用0停用',
  remark VARCHAR(255) DEFAULT '' COMMENT '说明',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_health_tag_code (tag_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='健康标签与营养约束表';

-- 3. 菜品表
CREATE TABLE IF NOT EXISTS dish (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  dish_name VARCHAR(100) NOT NULL COMMENT '菜品名称',
  category VARCHAR(50) NOT NULL COMMENT '分类：主食/荤菜/素菜/汤品',
  ingredients VARCHAR(255) DEFAULT '' COMMENT '主要食材',
  taboo_tags VARCHAR(255) DEFAULT '' COMMENT '忌口冲突标签，如海鲜、高糖、高盐',
  unit_cost DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '单份成本',
  capacity_limit INT DEFAULT 1000 COMMENT '单餐备餐能力上限',
  status TINYINT(1) DEFAULT 1 COMMENT '状态 1启用0停用',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_dish_category_status (category, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜品库表';

-- 4. 营养成分表
CREATE TABLE IF NOT EXISTS nutrition (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  dish_id BIGINT NOT NULL COMMENT '菜品ID',
  kcal DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '热量(kcal)',
  protein DECIMAL(10,2) DEFAULT 0 COMMENT '蛋白质(g)',
  fat DECIMAL(10,2) DEFAULT 0 COMMENT '脂肪(g)',
  carb DECIMAL(10,2) DEFAULT 0 COMMENT '碳水(g)',
  sodium DECIMAL(10,2) DEFAULT 0 COMMENT '钠(mg)',
  fiber DECIMAL(10,2) DEFAULT 0 COMMENT '膳食纤维(g)',
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_nutrition_dish (dish_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜品营养成分表';

-- 5. 食谱/配餐表
CREATE TABLE IF NOT EXISTS recipe (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  recipe_name VARCHAR(100) NOT NULL COMMENT '食谱名称',
  week_no VARCHAR(20) NOT NULL COMMENT '周次，如2026-W12',
  meal_date DATE NOT NULL COMMENT '适用日期',
  meal_type VARCHAR(20) NOT NULL COMMENT '餐次：BREAKFAST/LUNCH/DINNER',
  target_tag_id BIGINT DEFAULT NULL COMMENT '适用健康标签ID',
  dish_ids VARCHAR(500) NOT NULL COMMENT '菜品ID组合，逗号分隔',
  total_kcal DECIMAL(10,2) DEFAULT 0 COMMENT '总热量',
  total_cost DECIMAL(10,2) DEFAULT 0 COMMENT '总成本',
  status VARCHAR(20) DEFAULT 'DRAFT' COMMENT '状态：DRAFT/WAIT_CONFIRM/CONFIRMED/PUBLISHED/REVOKED',
  confirm_by VARCHAR(50) DEFAULT '' COMMENT '营养师确认人',
  confirm_opinion VARCHAR(255) DEFAULT '' COMMENT '确认/撤回意见',
  confirm_time DATETIME DEFAULT NULL COMMENT '确认时间',
  attachment_url VARCHAR(255) DEFAULT '' COMMENT '附件地址',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_recipe_date_meal (meal_date, meal_type),
  KEY idx_recipe_tag_status (target_tag_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='周食谱与营养配餐表';

-- 6. 订餐表（避免 order 关键字，命名为 canteen_order）
CREATE TABLE IF NOT EXISTS canteen_order (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  order_no VARCHAR(64) NOT NULL COMMENT '订单号',
  resident_id BIGINT NOT NULL COMMENT '居民ID',
  recipe_id BIGINT NOT NULL COMMENT '食谱ID',
  meal_date DATE NOT NULL COMMENT '用餐日期',
  meal_type VARCHAR(20) NOT NULL COMMENT '餐次',
  quantity INT NOT NULL DEFAULT 1 COMMENT '份数',
  amount DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '金额',
  status VARCHAR(20) DEFAULT 'CREATED' COMMENT '状态：CREATED/PREPARING/DELIVERING/DELIVERED/COMPLETED/CANCELED',
  delivery_address VARCHAR(255) DEFAULT '' COMMENT '配送地址',
  satisfaction TINYINT DEFAULT NULL COMMENT '满意度1-5',
  delivered_at DATETIME DEFAULT NULL COMMENT '首次进入已送达时间',
  completed_at DATETIME DEFAULT NULL COMMENT '进入已完成时间',
  review_deadline DATETIME DEFAULT NULL COMMENT '评价截止时间（首次进入可评价状态起7天）',
  idempotent_key VARCHAR(64) DEFAULT '' COMMENT '幂等键',
  version INT DEFAULT 0 COMMENT '乐观锁版本号',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_order_no (order_no),
  idempotent_key_gen VARCHAR(80) GENERATED ALWAYS AS (IF(idempotent_key = '', NULL, idempotent_key)) STORED COMMENT '幂等键（空值不参与唯一约束）',
  UNIQUE KEY uk_resident_meal (resident_id, meal_date, meal_type),
  UNIQUE KEY uk_order_idemp (idempotent_key_gen),
  KEY idx_order_meal_summary (meal_date, meal_type, status),
  KEY idx_order_resident (resident_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订餐与配送表';

-- 7. 审计日志表
CREATE TABLE IF NOT EXISTS audit_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  operator VARCHAR(50) NOT NULL COMMENT '操作人',
  role VARCHAR(30) DEFAULT '' COMMENT '角色',
  module VARCHAR(50) NOT NULL COMMENT '业务模块',
  action VARCHAR(100) NOT NULL COMMENT '操作动作',
  biz_id VARCHAR(64) DEFAULT '' COMMENT '业务ID',
  before_status VARCHAR(50) DEFAULT '' COMMENT '变更前状态',
  after_status VARCHAR(50) DEFAULT '' COMMENT '变更后状态',
  opinion VARCHAR(255) DEFAULT '' COMMENT '意见/备注',
  request_ip VARCHAR(50) DEFAULT '' COMMENT '请求IP',
  success TINYINT(1) DEFAULT 1 COMMENT '是否成功',
  error_msg VARCHAR(255) DEFAULT '' COMMENT '异常信息',
  retry_count INT DEFAULT 0 COMMENT '已重试次数',
  last_retry_time DATETIME DEFAULT NULL COMMENT '最近一次重试时间',
  retry_status VARCHAR(20) DEFAULT '' COMMENT '重试状态：RESOLVED/EXHAUSTED/''',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  KEY idx_audit_module_time (module, create_time),
  KEY idx_audit_operator (operator)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='关键操作审计日志表';

-- 8. 系统用户表（四角色账号，密码为加盐 SHA-256 哈希）
CREATE TABLE IF NOT EXISTS canteen_user (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  username VARCHAR(50) NOT NULL COMMENT '登录账号',
  password VARCHAR(128) NOT NULL COMMENT '密码哈希（盐+SHA-256）',
  role VARCHAR(30) NOT NULL COMMENT '角色：ADMIN/NUTRITIONIST/KITCHEN/RESIDENT',
  role_name VARCHAR(50) DEFAULT '' COMMENT '角色名称',
  real_name VARCHAR(50) DEFAULT '' COMMENT '姓名',
  resident_id BIGINT DEFAULT NULL COMMENT '居民账号绑定的居民档案ID',
  status TINYINT(1) DEFAULT 1 COMMENT '状态 1启用0停用',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_user_username (username),
  KEY idx_user_resident (resident_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户表';

-- 9. 高权限账号注册申请表（居民自助注册直接生效；管理端角色须管理员审核通过或后台创建）
CREATE TABLE IF NOT EXISTS account_apply (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  username VARCHAR(50) NOT NULL COMMENT '申请的登录账号',
  password VARCHAR(128) NOT NULL COMMENT '密码哈希（盐+SHA-256），审核通过后写入账号表',
  real_name VARCHAR(50) NOT NULL COMMENT '姓名',
  role VARCHAR(30) NOT NULL COMMENT '申请角色：ADMIN/NUTRITIONIST/KITCHEN',
  phone VARCHAR(30) DEFAULT '' COMMENT '联系电话（选填）',
  reason VARCHAR(255) DEFAULT '' COMMENT '申请说明',
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING待审核/APPROVED已通过/REJECTED已拒绝',
  opinion VARCHAR(255) DEFAULT '' COMMENT '审核意见',
  audit_by VARCHAR(50) DEFAULT '' COMMENT '审核人',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '申请时间',
  audit_time DATETIME DEFAULT NULL COMMENT '审核时间',
  KEY idx_apply_status (status),
  KEY idx_apply_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='高权限账号注册申请及审核表';

-- 10. 订单满意度评价表（原始评价只增不改）
CREATE TABLE IF NOT EXISTS meal_review (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  order_id BIGINT NOT NULL COMMENT '订单ID，一单只能评价一次',
  resident_id BIGINT NOT NULL COMMENT '订单归属居民ID',
  user_id BIGINT DEFAULT NULL COMMENT '提交账号ID（仅用于内部校验，不对外展示）',
  overall_score TINYINT NOT NULL COMMENT '总体满意度1-5，必填',
  taste_score TINYINT DEFAULT NULL COMMENT '口味1-5，选填',
  portion_score TINYINT DEFAULT NULL COMMENT '分量1-5，选填',
  freshness_score TINYINT DEFAULT NULL COMMENT '温度/新鲜度1-5，选填',
  service_score TINYINT DEFAULT NULL COMMENT '配送/服务1-5，选填',
  tag_codes VARCHAR(255) DEFAULT '' COMMENT '快捷标签编码，逗号分隔',
  feedback VARCHAR(500) DEFAULT '' COMMENT '文字反馈，选填',
  anonymous TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否匿名展示 1是0否',
  negative TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否差评（总体评分<=2）',
  handling_status VARCHAR(20) NOT NULL DEFAULT 'NONE' COMMENT 'NONE无/PENDING待处理/IN_PROGRESS跟进中/RESOLVED已处理/CLOSED无需处理',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '评价提交时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_review_order (order_id),
  KEY idx_review_created (created_at),
  KEY idx_review_resident (resident_id),
  KEY idx_review_negative_status (negative, handling_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单满意度评价表（原始评价只增不改）';

-- 11. 差评回访/售后跟进记录表
CREATE TABLE IF NOT EXISTS meal_review_followup (
  id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键',
  review_id BIGINT NOT NULL COMMENT '评价ID',
  handling_status VARCHAR(20) NOT NULL COMMENT '本次处理后的状态：IN_PROGRESS/RESOLVED/CLOSED',
  follow_up_type VARCHAR(20) DEFAULT '' COMMENT '回访方式：PHONE/AFTER_SALES/ON_SITE/OTHER',
  note VARCHAR(500) NOT NULL COMMENT '处理说明',
  handler_id BIGINT DEFAULT NULL COMMENT '处理人账号ID',
  handler_name VARCHAR(50) DEFAULT '' COMMENT '处理人账号',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '处理时间',
  KEY idx_followup_review (review_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='差评回访/售后跟进记录表';
