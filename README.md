# 社区食堂营养配餐与特殊人群膳食系统

## 项目结构
- canteen-backend：Spring Boot 3 + MyBatis-Plus + Redis + RabbitMQ 后端
- canteen-frontend：Vue 3 + Vite + Axios 前端
- sql：MySQL 建表与初始化数据
- docker-compose.yml：MySQL、Redis、RabbitMQ 环境编排

## 启动步骤
1. `docker compose up -d` 启动 MySQL/Redis/RabbitMQ。
2. 在 MySQL 执行 `sql/schema.sql` 与 `sql/init_data.sql`。
3. 后端：`cd canteen-backend && mvn spring-boot:run`（默认 8080）。
4. 前端：`cd canteen-frontend && pnpm install && pnpm dev`（默认 5173，已代理 /api）。

## 测试账号
admin / nutrition / kitchen / resident，密码均为 123456，分别对应社区管理员、营养师、食堂厨师、居民。

## 主要接口
- POST /api/auth/login：登录并签发 Token
- GET/POST/DELETE /api/base/residents、/api/base/tags、/api/base/dishes、/api/base/nutrition：基础数据
- GET /api/recipe、POST /api/recipe/solve、/generate、/{id}/confirm、/{id}/withdraw、/{id}/publish：食谱
- GET/POST /api/order、/{id}/advance、/{id}/cancel：订餐与厨房流转
- GET /api/stats/summary、/simulation、/export、/audit、POST /api/stats/retry：统计、仿真与审计

## 并发与幂等说明
- 订餐使用 Redisson 按“居民-日期-餐次”加分布式锁，并依赖唯一约束兜底。
- 订单通过 idempotentKey 实现幂等；同一居民同一餐次只允许一份。
- 审计切面记录订单、食谱、基础数据关键操作，失败任务可通过 /api/stats/retry 重试。

## 验证记录
- 后端 `mvn -DskipTests compile`：BUILD SUCCESS。
- 前端 `vite build`：构建成功。
- 运行联调需本地先启动 Docker 中间件并导入 SQL，尚未在本地执行数据库实跑。
