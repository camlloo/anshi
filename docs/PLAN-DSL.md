# 给药计划 DSL 规范 v1（plan 包内核）

> 为什么不用 cron：cron 表达不了"**隔天一次**（按起始日锚定滚动）""**每周二四六**""**一周 21mg 连吃 7 天后减半**""**早饭后 30 分钟**（跟着长辈饭点走）"这类给药语义；而且 cron 是"触发时刻"模型，给药需要的是"**展开日期序列**"模型。本项目自定义一份 JSON spec，由纯域代码展开——这套语义层就是简历上"计划引擎"四个字的实体。

## 1. 形态（存 `t_dose_plan.spec`）

```json
{
  "freq":    { "type": "WEEKLY", "days": [2, 4, 6] },
  "times":   [ { "slot": "after_breakfast", "offset_min": 30 } ],
  "course":  { "until": "2026-12-31" },
  "taper":   null,
  "missPolicy": "TAKE_ASAP",
  "doseText": "1 片（25mg）"
}
```

## 2. 频次语义（freq.type）

| type | 参数 | 展开语义 | 面试考点 |
|---|---|---|---|
| `DAILY` | `perDay: 1-3` 次，配 `times` | 每天 1-3 个时点 | 基础情形 |
| `WEEKLY` | `days:[1..7]`（周一=1） | 命中日各生成时点 | **周日归 7 还是 1**（ISO `DayOfWeek`），必须显式声明并在单测钉死 |
| `EVERY_N_DAYS` | `n: 2`（隔日）、`n: 3` | **`dayDiff(anchorDate, d) % n == 0`** | 核心差异点：隔日≠"单号日期"。anchor=1-31 时，2-1 是否吃？我们的语义是**按锚定日差值取模**，跨月自然滚动，`anchorDate` 持久化后永不隐式重锚 |
| `SINGLE` | 指定日 N 次 | 术前药等一次性 | |

## 3. 时间锚定（times[].slot）

绝对时刻之外全部锚定到**该长辈的饭点时钟**（`t_elder.meal_clock`，JSON）：

| slot | 含义 |
|---|---|
| `at_breakfast` / `after_breakfast` / `before_breakfast` | 饭点 ± offset_min（默认 餐后 30、餐前 30） |
| `fixed` | 直接 `time: "21:00"` |
| `bedtime` | 长辈档案 `bedtime`（默认 22:00）±offset |

锚点解析在**展开日**进行（长辈改了饭点，只影响未展开的天，已生成的 dose 不动）——"配置生效边界"是产品语义，面试可讲。

## 4. 疗程与递减（course / taper）

- `course.until`：日期截止；`course.days: 7`：锚定日起 N 天。
- `taper`：按周期表分段改剂量文本与开关（不展开成 dose 数量字段——本工具管"吃不吃/几点吃"，**剂量只做展示文本**，规避医疗风险）：
  ```json
  "taper": [ {"for_days": 7, "doseText": "20mg"},
             {"for_days": 7, "doseText": "10mg"},
             {"end": true,  "action": "STOP_WITH_NOTICE"} ]
  ```
- 递减末尾 `STOP_WITH_NOTICE`：到期自动生成一条"疗程结束"通知，方案转 EXPIRED。

## 5. 漏服策略（missPolicy）

预设三枚举，**无自由文本、无模型生成**（I-1）：

- `SKIP`：跳过并记漏服（"漏了就跳过"型，如降压药）；
- `TAKE_ASAP(deadline_min: 240)`：窗口内补服提醒，超时记漏；
- `HALVE_NOTICE`：不自动决定，推送监督者"请咨询医生"占位文案（说明书禁忌的保守兜底）。

## 6. 展开算法（PlanExpander）

```
expand(plan, from, to, elder.mealClock, clock):
    days = []
    d = max(plan.anchorDate, from)
    while d <= to:
        if !inCourse(d) or stoppedByTaper(d): break
        if matches(d, plan.freq):                    # WEEKLY: dow in days; EVERY_N_DAYS: diff% n==0; DAILY: 恒真
            for t in plan.times: days += resolveAnchor(d, t, mealClock)
    return dedup(days).sorted()                      # 同药同时点碰撞去重（规则错误，进告警）
```

- **滚动窗口**：每日 00:30 定时任务把每个 ACTIVE plan 展开至 `today+14d`；物化进 `t_dose_record`，`unique(plan_id, planned_at)` 幂等——重复执行不产生重复行。
- **懒展开兜底**：对账 Job 发现窗口外的 dose 缺失 → 现场补展开。
- **变更=版本**：编辑方案生成 `version+1` 新 spec；旧 version 未过期 dose → 批量 `CANCELLED`（留事件）；新 version 从今起展开。历史 dose 永不改动（I-2）。

## 7. 解析期静态校验（非法 spec 拒绝入库）

1. `EVERY_N_DAYS.n ∈ [2, 14]`；`WEEKLY.days` 非空且 ∈1-7；
2. `times` 数量 ≤ 4；**饭点/睡前 slot 不重复**（重复=配置错误）；`fixed` 可多个（q8h、每日两次、术前一日多次）但时刻互异，且必须有合法 time；
3. `course.until ≥ anchorDate`；`taper` 周期之和 ≤ 疗程长度；
4. `missPolicy` 与 freq 兼容（`SINGLE` 禁 `TAKE_ASAP`）；
5. 展开 dry-run：未来 14 天试算，空结果直接拒绝（"这个方案一颗药都不会生成"是用户配错的黄金信号）；同时点冲突产生 warnings。

## 8. 单测矩阵（M1 验收）

| 用例 | 钉死的行为 |
|---|---|
| anchor=1-31, n=2 跨 2 月 | **2-2 吃、2-1 不吃**（按差值，不按日历奇偶；若按"单号日期"则 2-1 吃——这正是语义差异点。锚定日当天即第一剂） |
| 2028-2-27 起 n=2 | 2-29 吃（闰日），3-1 停 |
| WEEKLY[2,4,6] 跨年月 | ISO 星期正确 |
| 饭点变更 | 已生成 dose 不动、新展开用新值 |
| 12-31→1-1 跨年 + course.days=7 | 截断正确 |
| 2-29 anchor + WEEKLY | 非法输入=不可能；EVERY_N_DAYS 正常滚动 |
| 同一 plan 并发展开 3 次 | 表行数=1 次（唯一索引） |
| taper 7+7 递减 | 剂量文本切换日精确、STOP_WITH_NOTICE 恰好一条 |
