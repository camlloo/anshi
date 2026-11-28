# 「按时 AnShi」开发文档 —— 长辈用药计划引擎 + 家庭协同监督

> **一句话**：把"记得吃药"从靠回忆变成一套系统：复杂给药方案（隔日/周频/餐时锚点/递减疗程）自动展开成每日服药单；漏服按升级链惊动家人；拍照建档 AI 只做草稿、人做决定；每周给全家一份依从率报告。
>
> 简历标题：**「按时 · 长辈用药计划引擎与家庭协同监督平台」**。创新全部落在产品功能层（给药规则引擎 + 漏服升级链 + AI 三道闸），零算法门槛，全部技术点在你的现有栈内（Boot3 / MySQL / Redis / MyBatis-Plus / Vue3 / LLM API）。

## 1. 角色与主流程（30 秒）

- **监督者**（子女）：建长辈档案、录入药单、看今日总览与周报、接收漏服升级通知。
- **长辈**（本人可选启用）：超大字号"今日服药卡"，每颗药一个【已服用】大按钮。

主流程：拍照/手动建档 → 确认给药方案 → 引擎滚动展开未来 N 天服药单 → 到点提醒 → 长辈确认 or 超时升级（再催→通知家人→记漏服+补服建议）→ 每周依从率报告。

## 2. 三条设计不变量（防跑偏，也是面试主线）

| # | 不变量 | 落地 |
|---|--------|------|
| I-1 | **AI 只产草稿，引擎做判定，人做决定** | 拍照建档：LLM 输出结构化草稿 → schema 校验 → 人工确认编辑页 → 激活；交互冲突由手写规则库裁定，LLM 无权写入方案 |
| I-2 | **每一颗药都是物化记录，状态只走状态机，一切留痕** | `t_dose_record` 预生成 + `(plan_id, planned_at)` 唯一索引幂等；状态迁移仅经状态机且写 `t_dose_event` 审计流 |
| I-3 | **提醒任务不丢、不重、可验证** | Redis ZSET 延迟队列（快）+ DB 对账扫描（慢）双通道；通知投递幂等键 `dedup_key` 唯一索引；全链路可注入 `Clock` 做时间旅行测试 |

## 3. 技术栈

| 层 | 选型 | 一句话理由 |
|---|------|-----------|
| 运行时 | JDK 21 + Spring Boot 3.3 | 现状匹配 |
| 存储 | MySQL 8 + Flyway | 版本化建表 |
| 调度/缓存 | Redis 7（ZSET 延迟队列、计数器、分布式锁） | 不引 MQ/XXL-JOB，延迟任务自研双通道——这本身就是考点 |
| ORM | MyBatis-Plus | 现状匹配 |
| 认证 | Spring Security + JWT（jjwt） | 双角色（监督者/长辈） |
| 实时 | SSE（漏服升级推给监督者控制台） | 比 WebSocket 轻，够用 |
| LLM | OpenAI 兼容协议；文本 DeepSeek、视觉 GLM-4V/Kimi（无 key 用 MockProvider） | 只做建档草稿解析，三道闸 |
| 前端 | Vue3 + Vite + Pinia | 监督者控制台 + 长辈极简视图两套皮肤 |
| 测试 | JUnit5 + 纯域单测（plan 包零 Spring 依赖） | 引擎是单测主场 |

## 4. 后端分包

```
dev.anshi
├── config/        # Web/Security/Redis/Clock(可注入虚拟时钟，演示时间加速)
├── common/        # Result、异常、常量
├── family/        # 用户、长辈档案、家庭成员角色(OWNER/GUARDIAN)、饭点时钟
├── medication/    # 药品实例、拍照建档 intake、禁忌规则库检查
├── plan/          # ★给药计划 DSL：模型、解析、校验、展开引擎（纯 Java 域，零 Spring）
├── dose/          # 服药单物化、状态机、延迟调度、升级链
├── notify/        # 投递管道：模板→渠道(站内/SMS模拟)→状态机→退避重试→死信
├── report/        # 依从率、漏服分布(星期×时段)、周环比
└── persistence/   # PO/Mapper，域对象与 PO 分离
```

**分层纪律**（沿用你审过的原则）：`plan` 是纯领域内核——输入 `(ScheduleSpec, anchorDate, range)` 输出服药时点序列，可脱离数据库/Redis/LLM 单测；`dose` 与 `notify` 是两条状态机；`intake` 是唯一 LLM 触点且只进"草稿"表。

## 5. 数据模型（9 表，Flyway V1）

| 表 | 关键字段 | 说明 |
|---|---|---|
| `t_user` | username, phone, password_hash | 监督者/长辈共用账号，登录方式分开（长辈手机验证码简化） |
| `t_elder` | owner_user_id, name, birthday, meal_clock(JSON 早中晚餐点), settings | 长辈档案 |
| `t_family_member` | elder_id, user_id, role | 一 elder 多监护人 |
| `t_medication` | elder_id, name, spec, image_url, source(MANUAL/SCAN), status | 药品实例 |
| `t_dose_plan` | medication_id, spec(JSON, 见 PLAN-DSL.md), anchor_date, end_date, **version**, status | 方案主体；改版=新 version |
| `t_dose_record` | plan_id, plan_version, elder_id, planned_at, status(PENDING/TAKEN/SKIPPED/MISSED), taken_at, unique(plan_id, planned_at) | 物化服药单，幂等重生成的根 |
| `t_dose_event` | dose_id, from_status, to_status, actor, detail(JSON) | 审计流（I-2 的"一切留痕"） |
| `t_notification` | dedup_key(unique), elder_id, channel, template_code, biz_type/biz_id, status(PENDING/SENT/FAILED/DEAD), retry_count, next_retry_at | 投递流水（内部消息中心） |
| `t_drug_rule` | drug_a, drug_b, severity, advice | 手写交互/禁忌规则库（50 条起步，明确标注 demo 数据） |

## 6. 三条核心链路

**建档链**（I-1）：拍照 → VisionProvider 解析草稿 JSON（schema 校验失败→修复回路重试≤2→转手动）→ 落草稿 → **人工确认编辑页**（剂量/频次/餐点可改）→ 激活时跑禁忌规则库（命中黄卡警示，需二次确认）→ 方案生效。

**每日服药链**（I-2/I-3）：`plan` 滚动任务每日展开未来 14 天 dose → 每个 dose 注册 3 个延迟点到（提醒时刻 / T+30min 未确认再催 / T+2h 升级）进 Redis ZSET → 长辈点【已服用】状态机 CAS 迁移；调度器 tick 弹出到期任务执行（发通知/升级），**对账 Job 每 5 分钟**扫"已过时点但状态仍 PENDING 且无在队任务"补挂（重启/丢失兜底）→ 升级动作：站内/SSE 推监督者 + SMS 模拟渠道。

**变更链**：编辑方案 → 新 version → 该 plan 历史 dose 全部冻结不动 → 新 version 从"今天"起重生成未来 dose（唯一索引天然防重）→ 旧 version 未过期 dose 批量 CANCELLED 留痕。

## 7. 里程碑（每个都有客观验收 + 复述门）

| 阶段 | 内容 | 验收标准 |
|---|---|---|
| M0 | 脚手架：Boot3 工程、Flyway 9 表、Redis 连通、Security+JWT、虚拟 Clock | `mvn test` 绿；启动 healthcheck 过 |
| M1 | **plan 引擎**：DSL 解析/静态校验/展开器（daily/weekly/everyNDays/course/taper × 餐点锚定）+ 滚动重生成 | 单测矩阵：**跨月/跨年/闰年 2-29/anchor 在月中** 等边界全覆盖；同一输入重算结果恒等（幂等测试） |
| M2 | **dose 状态机 + 延迟双通道 + notify 管道**：ZSET 调度器、对账 Job、退避重试、死信、dedup 幂等 | 时间旅行测试：虚拟时钟拨过一整天，模拟"全按时/30min 未点/直接漏"三种剧本，断言通知与状态序列**逐条精确匹配**；kill -9 重启后不丢不重 |
| M3 | 建档链：手动 CRUD + intake 三道闸 + 禁忌规则库（50 条 demo 数据） | 照片→草稿→确认→生效全链；配伍禁忌弹黄卡且留审计 |
| M4 | report：依从率/漏服星期×时段热力/周环比 + 家庭组权限 | 指标对着手算样例核验 |
| M5 | Vue3：长辈大字号视图/监督者控制台/建档向导/周报页；README；`docs/面试答题卡.md` | "奶奶剧本"端到端：4 药 2 监护人 7 天模拟时间跑通 |

**复述门（防问炸流程）**：每阶段完成后，你先向我复述该模块（是什么→为什么这么设计→出故障怎么办），我按三层追问，问题与标准答案沉淀进 `docs/面试答题卡.md`，过了这关才进下一阶段。

## 8. 运行

```bash
# 后端（Windows 或 WSL 均可；DB/Redis 默认 localhost，环境变量可覆盖）
cd server && mvn spring-boot:run
#   ANSHI_DB_URL / ANSHI_DB_USER / ANSHI_DB_PASS
#   ANSHI_REDIS_HOST / ANSHI_REDIS_PASS
#   ANSHI_LLM_BASE_URL / ANSHI_LLM_API_KEY        （不配→MockProvider，功能全通）
#   ANSHI_CLOCK_MODE=virtual                       （演示时间加速）
# 前端
cd web && npm i && npm run dev
```

## 9. 红线与合规

- 定位**提醒与家庭协同工具，非医疗建议**：界面与 README 显式声明；补服策略来自预设规则而非模型生成；不做诊断、不做用药推荐。
- 不做：真短信通道（模拟渠道替代）、电子处方、商城/付费、算法优化类炫技。
- 视觉解析无 key 时走 Mock，不阻塞任何开发。
