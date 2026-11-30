# 按时 AnShi · 长辈用药计划引擎与家庭协同监督平台

> 把"记得吃药"从靠回忆变成一套系统：复杂给药方案（隔日/周频/餐时锚点/递减疗程）自动展开成每日服药单；漏服按升级链惊动家人；拍照建档 AI 只做草稿、人做决定；每周给全家一份依从率报告。
>
> **定位：服药提醒与家庭协同工具，非医疗建议。** 补服策略来自预设规则而非模型生成；不做诊断、不做用药推荐。

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | JDK 21 · Spring Boot 3.3 · MyBatis-Plus · Flyway · Spring Security + JWT (jjwt) |
| 存储 | MySQL 8（9 张表） · Redis 7（ZSET 延迟队列 / 配对码 / 草稿暂存） |
| 实时 | SSE（漏服/服用/升级推给家人控制台） |
| AI | OpenAI 兼容协议视觉解析（GLM-4V）；无 key 自动降级 MockProvider |
| 前端 | Vue3 + Vite + Pinia + vue-router（暖光风格，手机 App 形态 × 网页承载） |
| 测试 | JUnit5 · 114 个测试 · 虚拟时钟时间旅行 · 奶奶剧本端到端 |

## 运行

```bash
# 后端（默认连 localhost 的 MySQL/Redis，环境变量可覆盖）
cd server && mvn spring-boot:run
#   ANSHI_DB_URL / ANSHI_DB_USER / ANSHI_DB_PASS
#   ANSHI_REDIS_HOST / ANSHI_REDIS_PASS
#   ANSHI_LLM_BASE_URL / ANSHI_LLM_API_KEY        （不配 → MockProvider，功能全通）
#   ANSHI_CLOCK_MODE=virtual                       （演示时间加速）
#   ANSHI_CLOCK_VIRTUAL_START=2026-01-01T08:00:00

# 前端
cd web && npm i && npm run dev                  # http://localhost:5173
```

- 家人版：`/#/app/*`（注册登录 → 家庭页创建长辈档案 → 今日页建档向导）
- 长辈版：`/#/elder/pair` 输入家人页的 6 位配对码（免注册，短令牌 12h）

## 三条设计不变量（面试主线）

| # | 不变量 | 落地 |
|---|---|---|
| I-1 | **AI 只产草稿，引擎做判定，人做决定** | 拍照解析 → schema 校验+修复回路（≤2）→ 草稿只进 Redis(TTL 24h) → 人工确认编辑 → 激活跑手写禁忌规则库（命中黄卡需二次确认并留痕）；LLM 无权写入方案 |
| I-2 | **每一颗药都是物化记录，状态只走状态机，一切留痕** | `t_dose_record` 预生成 + `unique(plan_id, planned_at)` 幂等；迁移仅经状态机（MISSED 只能 SCHEDULER、CANCELLED 只能 SYSTEM）且写 `t_dose_event` 审计流；历史 dose 永不改动 |
| I-3 | **提醒任务不丢、不重、可验证** | Redis ZSET 快通道（每秒 tick，ZREM 认领）+ DB 对账慢通道（每 5 分钟补动作+重挂任务）；通知 `dedup_key` 唯一索引幂等；全链路注入 `Clock` 做时间旅行测试 |

## 核心链路

- **建档链**：拍照 → VisionProvider 草稿（schema 校验失败→修复回路≤2→转手动）→ 人工确认 → 禁忌规则库黄卡（confirmWarnings 二次提交+留痕）→ 方案生效（静态校验 2101 / dry-run 2102 / 立即物化 14 天）
- **每日服药链**：00:30 滚动展开未来 14 天 → 每剂按 missPolicy 注册延迟任务（提醒/再催 T+30/升级家人 T+2h/记漏 deadline）→ 长辈点【已服用】CAS 幂等 → 漏服升级链 → 站内/SSE + SMS 模拟
- **变更链**：编辑方案 → version+1 → 旧版本未来 dose 批量 CANCELLED 留事件 → 新版本从今天起重生成（同 plannedAt 由 SYSTEM 重开机制接管）→ anchor 永不隐式重锚
- **周报**：依从率（TAKEN/已结算）· 漏服 7×4 矩阵（星期×时段）· 周环比 · 规则模板 insights（非 LLM）

## 里程碑

| 阶段 | 内容 | 验收 |
|---|---|---|
| M0 | 脚手架：Boot3、Flyway 9 表、Redis、Security+JWT、虚拟 Clock | mvn test 绿 + healthcheck |
| M1 | plan 引擎：DSL 解析/静态校验/展开器（闰年·跨年·隔日取模·taper） | §8 单测矩阵 |
| M2 | dose 状态机 + ZSET 延迟双通道 + notify 管道 | 三剧本逐条断言 + kill -9 恢复 |
| M3 | 建档链：档案 CRUD + intake 三道闸 + 禁忌规则库 50 条 | 照片→草稿→确认→生效全链 |
| M4 | 周报 + 家庭组权限（OWNER 收口）+ 变更链 | 指标手算核验 |
| M5 | Vue3 双端前端 + 配对码 + 奶奶剧本端到端 + 本 README | 4 药 2 监护人 7 天模拟跑通 |

面试问答沉淀见 [docs/面试答题卡.md](docs/面试答题卡.md)；交互原型见 [prototype/index.html](prototype/index.html)。

## 红线与合规

- 界面与 README 显式声明：**提醒工具，非医疗建议**；补服策略来自预设规则而非模型生成
- 不做真短信通道（模拟渠道）、电子处方、商城付费、算法炫技
- 禁忌规则库为演示数据，真实使用须接入权威药物数据库

## 目录

```
server/   后端（dev.anshi: plan 纯域内核 / dose 状态机与调度 / notify 投递 / medication 建档 / report 周报 / family 档案）
web/      Vue3 前端（家人版控制台 + 长辈版大字号视图）
docs/     设计文档（DEVELOPMENT / API / PLAN-DSL）+ 面试答题卡
prototype/ 暖光风格交互原型
```
