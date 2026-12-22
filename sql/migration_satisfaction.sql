USE canteen_diet;

-- 满意度评价升级：仅执行一次。历史已完成订单的 delivered_at / review_deadline 保持 NULL，不开放评价。
ALTER TABLE canteen_order
  MODIFY COLUMN status VARCHAR(20) DEFAULT 'CREATED'
    COMMENT '状态：CREATED/PREPARING/DELIVERING/DELIVERED/COMPLETED/CANCELED',
  ADD COLUMN delivered_at DATETIME DEFAULT NULL COMMENT '首次进入已送达时间',
  ADD COLUMN completed_at DATETIME DEFAULT NULL COMMENT '进入已完成时间',
  ADD COLUMN review_deadline DATETIME DEFAULT NULL COMMENT '评价截止时间（首次进入可评价状态起7天）';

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
