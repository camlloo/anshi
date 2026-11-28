# 「按时」API 规范 v1

- Base `/api`；统一响应 `{code, msg, data}`；鉴权 JWT（双角色：监督者 / 长辈端短令牌）
- 长辈端令牌粒度：绑定单个 `elder_id`，只能读写自己的 dose——**长辈手机丢失不影响其他档案**（权限设计点）

## auth / family

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/auth/register` `/auth/login` | 监督者账号 |
| POST | `/auth/elder-code` | 长辈档案生成 6 位配对码 → 长辈平板输入换短令牌（免注册） |
| POST | `/elders` | 建长辈档案（姓名/生日/饭点时钟/作息） |
| GET | `/elders` · PUT `/elders/{id}` | 我监护的长辈列表 / 编辑（**饭点修改只影响未展开的 dose**） |
| POST | `/elders/{id}/members` | 邀请其他监护人（按手机号，role=GUARDIAN） |

## medication / plan / intake

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/intake/draft` | multipart 图片 → VisionProvider 解析草稿（schema 校验+修复回路，失败返回"请手动录入"降级态）；**草稿只进 Redis（TTL 24h），不落正式表**（I-1） |
| POST | `/elders/{id}/medications` | 手动建档 或 确认草稿（携带草稿 id + 用户修订后的字段）；服务端跑禁忌规则库 → 命中返回 `{warnings:[{rule, severity, advice}]}`，需带 `confirmWarnings=true` 二次提交 |
| GET | `/medications?elderId=` | 药单列表（含 ACTIVE/EXPIRED/STOPPED） |
| POST | `/medications/{id}/plans` | 创建给药方案（body=PLAN-DSL spec，服务端静态校验+dry-run） |
| PUT | `/plans/{id}` | 修改方案 → 新 version + 未来重生成（旧 dose 批量 CANCELLED，见 DEVELOPMENT §6） |
| POST | `/plans/{id}/stop` | 停药（含原因，留事件） |

## dose（核心操作面）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/doses/today?elderId=` | 长辈端今日服药卡 / 监督者总览共用（含状态、升级阶段、missPolicy 文案） |
| POST | `/doses/{id}/take` | 确认服用（**CAS 幂等：重复点击/双击返回同一结果**，非首次返回 `{idempotent:true}`） |
| POST | `/doses/{id}/skip` | 主动跳过（原因枚举，走状态机 → 通知监督者） |
| GET | `/doses?elderId=&from=&to=` | 历史查询（分页，联 `t_dose_event` 出审计明细） |

状态机对外只读不可写：`MISSED/ESCALATED` 只能由调度器推进（接口返回 403 `STATE_ENGINE_ONLY`——面试可讲的权限收口）。

## notify / report / stream

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/notifications?elderId=&status=` | 投递流水（DEAD 支持人工重发 → 新 dedup_key 后缀重试） |
| GET | `/reports/weekly?elderId=&week=` | `{adherence, missedBySlot: 7×4 矩阵, trendVsLastWeek, insights[]}`（insights 为规则模板文案，非 LLM） |
| GET | `/stream` | **SSE**：监督者控制台订阅 `dose_missed / dose_taken / plan_expired` |

## 错误码

| code | 含义 |
|---|---|
| 10xx | 通用参数/鉴权 |
| 2101 | 方案 spec 静态校验失败（带字段级 errors，解析黄金信号） |
| 2102 | 方案 dry-run 展开为空 |
| 2103 | 禁忌规则命中（附 warnings，需 confirm） |
| 2201 | dose 状态非法迁移（状态机拒绝） |
| 2202 | 长辈令牌越权访问他人档案 |
| 2301 | 草稿解析失败（降级手动录入） |
| 2302 | 草稿 schema 校验不过（修复回路耗尽） |
