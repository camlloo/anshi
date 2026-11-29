# 「按时」M5 产品原型说明

> 可交互静态原型：`prototype/index.html`（自包含单文件，浏览器直接打开，无需构建）。
> 顶部工具条可切换「长辈版 / 家人版 / 两部并排」。所有数据为演示假数据，与后端 DTO 字段一一对应。
> **风格：暖光（自定义）** —— 已按用户要求迭代三版（纸感手作 → 编辑杂志风 → 暖光），最终采用「暖光」。

## 一、风格规范：暖光

像家里傍晚开的那盏灯和打开的药盒。关怀类产品的核心情绪是**温暖与安心**，而非临床或杂志感。

| 令牌 | 值 | 用途 |
|---|---|---|
| 背景 | `#FAF6F0` 暖米白 | 画布（长辈端头部有 165° 暖色渐变） |
| 卡片 | `#FFFFFF`，radius 20px，投影 `0 6px 20px rgba(140,95,40,.08)` | 全部内容卡 |
| 主色 | `#E8763A` 杏橙（深 `#C75E28`） | CTA、进度、圆环、选中态 |
| 文字 | `#33302B` 暖深棕黑 / `#8A857D` 暖灰 | 标题 800 / 次要 600 |
| 状态（功能语义色） | 已服 `#4C9E6F` · 待服 `#C98A1F` · 漏服 `#D45A4A` · 跳过 `#9C968B` | 家人端一眼读状态 |
| 圆角 | 卡 20px · 按钮 26px · 徽章 999px | 全圆角语言 |
| 动效 | 盖章 pop（420ms 回弹）、呼吸灯、按下位移；`prefers-reduced-motion` 全部关闭 | 只在确认时刻用力 |

### 两套皮肤

| | 长辈版 | 家人版 |
|---|---|---|
| 用户 | 74 岁的王秀兰 | 子女（监护人） |
| 签名交互 | **药盒格子卡**：圆徽时间悬于卡顶 + 弹性盖章 ✓ 反馈 | **橙色圆环依从率** + 暖色梯度漏服热力格 |
| 字号 | 30–34px 卡片、96px 大按钮、56px 时钟 | 13–26px 信息密度适中 |
| 导航 | 无 tab，单屏单任务 | 底部 5 tab |

### 已实现的无障碍与状态（Implementation Contract）

- `:focus-visible` 橙色焦点环；`prefers-reduced-motion` 关闭全部动效
- 加载态：拍照「解析中」呼吸球（1.2s 后自动进入草稿页，失败文案预告降级）
- 禁用态：停药原因为空时「确认停药」不可点
- 空态：周报「本周暂无服药记录」insight

## 二、屏幕清单与 API 映射

### 长辈版
| 屏 | 内容 | 对应后端 |
|---|---|---|
| E0 配对 | 6 位配对码大键盘（免注册登录） | `POST /auth/elder-code` → 长辈短令牌（12h，绑定单 elder） |
| E1 今日服药 | 时钟 + 进度 + 大药卡列表；漏服卡展示「已超过补服窗口」 | `GET /doses/today?elderId=`（含 missPolicy 文案） |
| — 盖章反馈 | 按「已服用」→ 全屏印章 ✓ +「16:30 前还能补服」 | `POST /doses/{id}/take`（CAS 幂等） |
| — 跳过弹层 | 没胃口 / 身体不舒服 / 其他 | `POST /doses/{id}/skip`（原因枚举 → 通知家人） |

### 家人版
| 屏 | 内容 | 对应后端 |
|---|---|---|
| G0 登录 | 账号密码 | `POST /auth/register` `/auth/login` |
| G1 今日（tab） | 长辈切换 chip；dose 卡 + 状态徽章 + 升级阶段说明；SSE 实时横幅 | `GET /doses/today` + `GET /stream`（dose_taken/missed/skipped/escalated） |
| G2 周报（tab） | 依从率圆环 66.7% + 环比 chip + **7×4 撕历格子热力** + insights | `GET /reports/weekly?elderId=&week=` |
| G3 药箱（tab） | 在服/已停用分组；方案版本、展开截止；变更/停药入口 | `GET /medications` + `PUT /plans/{id}` + `POST /plans/{id}/stop` |
| G4 消息（tab） | 通知流水；DEAD 卡「人工重发」按钮 | `GET /notifications?elderId=&status=` + `POST /notifications/{id}/resend` |
| G5 家庭（tab） | 档案 + 饭点时钟编辑；**长辈平板配对码**；成员 OWNER/GUARDIAN + 移除；邀请手机号 | `POST/GET/PUT /elders`、`POST /elders/{id}/members`、`DELETE /elders/{id}/members/{userId}` |
| W1–W4 建档向导 | 方式选择 → AI 草稿核对（频次/时点/漏服策略表单）→ **配伍黄卡**（confirmWarnings）→ 成功（14 天已展开） | `POST /intake/draft`（multipart）→ `POST /elders/{id}/medications`（2103 黄卡 → confirmWarnings=true）→ `POST /medications/{id}/plans`（2101/2102 拦截） |

## 三、关键设计决策（请重点确认）

1. **长辈端「盖章式已服用」**：按钮高 92px、字号 36px，按下有下压反馈；已服后卡片盖「已服用」章。漏服卡只读展示（状态由系统记录，长辈端不可改写——对应 2201 状态机收口）。
2. **长辈端无 tab、无管理入口**：长辈只做"看今天、点已服、必要时跳过"。配对码登录免注册。
3. **周报 7×4 热力**：行=周一..周日，列=早/午/晚/睡前，墨色深浅=漏服次数；依从率分母口径（待服/已取消不计入）直接写在卡片上，避免家人误读。
4. **消息页 DEAD 卡**：失败消息明示"已重试 5 次"并提供「人工重发」（对应 `:r{n}` 新编号重发）。
5. **配对码放在「家庭」tab**：长辈平板登录不建账号，码 24h 内过期自动刷新。
6. **黄卡文案**：明示"演示规则库，不构成医疗建议；是否继续由你和医生决定"（红线合规）。

## 四、原型中演示的异常与边界

- 漏服卡（长辈端 + 家人端都可见，解释升级链：T+30 再催 / T+2h 升级）
- 短信渠道 DEAD + 人工重发
- 配伍警示 WARN 黄卡（演示：氨氯地平 × 辛伐他汀）
- 方案变更 v3 的历史展示（"11月28日 由 08:00 变更至 12:30"）
- 停药后"14 条待服记录已取消并留痕"的说明文案

## 五、M5 实现映射（原型 → Vue3）

- 工程：`web/`（Vue3 + Vite + Pinia），两套路由：`/elder/*` 与 `/app/*`，手机宽度容器（max-width 430px 居中）
- 长辈版组件：PairCode → TodayCard（DoseCard/StampButton/SkipSheet）
- 家人版组件：TabBar + Today/Report(Heatmap)/Cabinet/Messages/Family + IntakeWizard（4 步）
- 实时：EventSource 订阅 `/api/stream` → Pinia store → 今日页横幅与徽章即时更新
