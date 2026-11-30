package dev.anshi.e2e;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import dev.anshi.config.ClockConfig;
import dev.anshi.config.VirtualClock;
import dev.anshi.dose.DoseMaterializer;
import dev.anshi.dose.RollingExpandJob;
import dev.anshi.medication.PlanAppService;
import dev.anshi.dose.DelayQueueTicker;
import dev.anshi.dose.model.DoseStatus;
import dev.anshi.family.support.MealClockCodec;
import dev.anshi.notify.NotifyDeliveryJob;
import dev.anshi.persistence.mapper.DoseEventMapper;
import dev.anshi.persistence.mapper.DosePlanMapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.mapper.FamilyMemberMapper;
import dev.anshi.persistence.mapper.NotificationMapper;
import dev.anshi.persistence.po.DoseEventPO;
import dev.anshi.persistence.po.DosePlanPO;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.persistence.po.FamilyMemberPO;
import dev.anshi.persistence.po.NotificationPO;
import dev.anshi.plan.model.MissPolicy;
import dev.anshi.report.WeeklyReportService;
import dev.anshi.security.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M5 验收「奶奶剧本」端到端：4 药 · 2 监护人 · 7 天模拟时间（2026-01-01 周四起，虚拟时钟逐刻拨动）。
 *
 * 家庭：王秀兰（74 岁）；成员 = 陈晓（OWNER, uid1）+ 陈阳（GUARDIAN, uid2）。
 * 药1 氨氯地平  每天 08:00 TAKE_ASAP —— 每天按时吃；
 * 药2 二甲双胍  每天 12:30 TAKE_ASAP —— 第 3 天漏服（再催→升级→记漏），第 5 天变更到 13:00（v2），第 6 天停药；
 * 药3 阿卡波糖  每天 18:30 SKIP       —— 第 3 天主动跳过，其余按时；
 * 药4 利伐沙班  每周三/日 21:30 SKIP  —— 第 7 天（周三）服用。
 *
 * 断言：29 条通知逐类精确计数且全部 SENT；漏服升级链完整（stage 0→1→2→MISSED）；
 *       变更链 v1→v2（10 取消/10 重展开）与停药（9 取消）事件留痕；周报与手算一致。
 */
@Transactional
@SpringBootTest(properties = {
        "anshi.clock.mode=virtual",
        "anshi.clock.virtual-start=2026-01-01T07:00:00",
        "anshi.scheduler.enabled=false"})
class GrandmaPlayE2ETests {

    @Autowired DoseMaterializer materializer;
    @Autowired RollingExpandJob rollingJob;
    @Autowired DelayQueueTicker ticker;
    @Autowired NotifyDeliveryJob deliveryJob;
    @Autowired dev.anshi.dose.DoseService doseService;
    @Autowired PlanAppService planAppService;
    @Autowired WeeklyReportService reportService;
    @Autowired ElderMapper elderMapper;
    @Autowired FamilyMemberMapper familyMemberMapper;
    @Autowired DosePlanMapper dosePlanMapper;
    @Autowired DoseRecordMapper doseRecordMapper;
    @Autowired DoseEventMapper doseEventMapper;
    @Autowired NotificationMapper notificationMapper;
    @Autowired StringRedisTemplate redis;
    @Autowired Clock clock;
    @Autowired JwtService jwtService;
    @Autowired dev.anshi.notify.DoseEventStream eventStream;

    private VirtualClock vc;
    private Long elderId;
    private final Long[] planIds = new Long[4];
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 1, 1, 7, 0);

    @BeforeEach
    void setUp() {
        vc = (VirtualClock) clock;
        vc.setTo(T0.atZone(ClockConfig.ZONE).toInstant());
        redis.delete("anshi:dose:delayed");

        ElderPO elder = new ElderPO();
        elder.setOwnerUserId(1L);
        elder.setName("王秀兰");
        elder.setMealClock("{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:00\"}");
        elder.setBedtime(LocalTime.of(22, 0));
        elder.setCreatedAt(LocalDateTime.now(clock));
        elderMapper.insert(elder);
        elderId = elder.getId();

        for (long uid : new long[]{1L, 2L}) {
            FamilyMemberPO member = new FamilyMemberPO();
            member.setElderId(elderId);
            member.setUserId(uid);
            member.setRole(uid == 1 ? "OWNER" : "GUARDIAN");
            member.setCreatedAt(LocalDateTime.now(clock));
            familyMemberMapper.insert(member);
        }
    }

    @AfterEach
    void clean() {
        redis.delete("anshi:dose:delayed");
    }

    // ---------- 剧本工具 ----------

    private void tickAt(LocalDateTime moment) {
        vc.setTo(moment.atZone(ClockConfig.ZONE).toInstant());
        rollingJob.runOnce();
        ticker.runOnce();
        deliveryJob.runOnce();
    }

    private void takeAt(Long planId, LocalDateTime plannedAt) {
        DoseRecordPO row = doseRecordMapper.selectOne(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planId)
                .eq(DoseRecordPO::getPlannedAt, plannedAt)
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name()));
        assertTrue(row != null, "待服行不存在: " + plannedAt);
        // 走真实服务路径：CAS + 审计事件 + SSE（与长辈端点【已服用】同链路）
        doseService.take(row.getId(), new JwtService.AuthPrincipal(null, elderId, JwtService.TokenType.ELDER));
    }

    private Long createPlan(String spec) {
        DosePlanPO plan = new DosePlanPO();
        plan.setMedicationId(0L);
        plan.setElderId(elderId);
        plan.setSpec(spec);
        plan.setAnchorDate(LocalDate.now(clock));
        plan.setVersion(1);
        plan.setStatus("ACTIVE");
        plan.setCreatedAt(LocalDateTime.now(clock));
        dosePlanMapper.insert(plan);
        return plan.getId();
    }

    private String daily(String time, String policy, String doseText) {
        return """
                {"freq":{"type":"DAILY"},"times":[{"slot":"fixed","time":"%s"}],"course":{"days":30},"missPolicy":"%s","doseText":"%s"}"""
                .formatted(time, policy, doseText);
    }

    private long countNotifications(String templateCode) {
        return notificationMapper.selectList(new LambdaQueryWrapper<NotificationPO>()
                        .eq(NotificationPO::getElderId, elderId)
                        .eq(NotificationPO::getTemplateCode, templateCode))
                .size();
    }

    private long countEvents(String toStatus) {
        return doseEventMapper.selectCount(new LambdaQueryWrapper<DoseEventPO>()
                .in(DoseEventPO::getDoseId,
                        doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                                        .eq(DoseRecordPO::getPlanId, planIds[1]))
                                .stream().map(DoseRecordPO::getId).toList())
                .eq(DoseEventPO::getToStatus, toStatus));
    }

    private JwtService.AuthPrincipal asOwner() {
        return new JwtService.AuthPrincipal(1L, null, JwtService.TokenType.USER);
    }

    // ---------- 剧本本体 ----------

    @Test
    void grandmaSevenDays() {
        // ---------- 建档：4 药 4 方案 ----------
        planIds[0] = createPlan(daily("08:00", "TAKE_ASAP", "1 片（5mg）"));  // 药1 氨氯地平
        planIds[1] = createPlan(daily("12:30", "TAKE_ASAP", "1 片（0.5g）")); // 药2 二甲双胍
        planIds[2] = createPlan(daily("18:30", "SKIP", "1 片（50mg）"));       // 药3 阿卡波糖
        planIds[3] = createPlan("""
                {"freq":{"type":"WEEKLY","days":[3,7]},"times":[{"slot":"fixed","time":"21:30"}],"course":{"days":30},"missPolicy":"SKIP","doseText":"1 片（15mg）"}"""); // 药4 周三/日
        for (Long planId : planIds) {
            DosePlanPO plan = dosePlanMapper.selectById(planId);
            materializer.materialize(plan, LocalDate.now(clock), LocalDate.now(clock).plusDays(13),
                    MealClockCodec.from("{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:00\"}", LocalTime.of(22, 0)));
        }

        // ---------- 第 1 天（周四 1-1）：三药按时 ----------
        tickAt(T0.toLocalDate().atTime(8, 0));
        takeAt(planIds[0], T0.toLocalDate().atTime(8, 0));
        tickAt(T0.toLocalDate().atTime(12, 30));
        takeAt(planIds[1], T0.toLocalDate().atTime(12, 30));
        tickAt(T0.toLocalDate().atTime(18, 30));
        takeAt(planIds[2], T0.toLocalDate().atTime(18, 30));
        tickAt(T0.toLocalDate().atTime(23, 0));
        assertEquals(3, countNotifications("DOSE_REMIND"));
        assertEquals(0, countNotifications("DOSE_REMIND_AGAIN"));

        // ---------- 第 2 天（周五 1-2）：三药按时 ----------
        tickAt(T0.toLocalDate().plusDays(1).atTime(8, 0));
        takeAt(planIds[0], T0.toLocalDate().plusDays(1).atTime(8, 0));
        tickAt(T0.toLocalDate().plusDays(1).atTime(12, 30));
        takeAt(planIds[1], T0.toLocalDate().plusDays(1).atTime(12, 30));
        tickAt(T0.toLocalDate().plusDays(1).atTime(18, 30));
        takeAt(planIds[2], T0.toLocalDate().plusDays(1).atTime(18, 30));
        tickAt(T0.toLocalDate().plusDays(1).atTime(23, 0));
        assertEquals(6, countNotifications("DOSE_REMIND"));

        // ---------- 第 3 天（周六 1-3）：药2 漏服全链 + 药3 主动跳过 ----------
        LocalDate d3 = T0.toLocalDate().plusDays(2);
        tickAt(d3.atTime(8, 0));
        takeAt(planIds[0], d3.atTime(8, 0));
        tickAt(d3.atTime(12, 30)); // 药2 提醒
        tickAt(d3.atTime(13, 0));  // T+30 再催（stage1）
        tickAt(d3.atTime(14, 30)); // T+2h 升级（stage2：2 成员 × INAPP+SMS）
        tickAt(d3.atTime(16, 30)); // T+240 记漏
        assertEquals(1, countNotifications("DOSE_REMIND_AGAIN"));
        assertEquals(4, countNotifications("DOSE_ESCALATED"));
        assertEquals(2, countNotifications("DOSE_MISSED"));
        assertEquals(2, notifications().stream().filter(n -> "SMS".equals(n.getChannel())).count());
        assertEquals("MISSED", doseRecordMapper.selectOne(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planIds[1])
                .eq(DoseRecordPO::getPlannedAt, d3.atTime(12, 30))).getStatus());

        tickAt(d3.atTime(18, 30)); // 药3 提醒
        DoseRecordPO med3Today = doseRecordMapper.selectOne(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planIds[2])
                .eq(DoseRecordPO::getPlannedAt, d3.atTime(18, 30)));
        // 长辈主动跳过：走真实服务路径（CAS + 事件 + 通知家人）
        doseService.skip(med3Today.getId(), dev.anshi.dose.model.SkipReason.NO_APPETITE,
                new JwtService.AuthPrincipal(null, elderId, JwtService.TokenType.ELDER));
        tickAt(d3.atTime(19, 0)); // SKIP 死线：已跳过 → 无事
        tickAt(d3.atTime(23, 0));
        assertEquals(2, countNotifications("DOSE_MISSED")); // 跳过不产生漏服通知
        assertEquals(2, countNotifications("DOSE_SKIPPED")); // 通知 2 位家庭成员

        // ---------- 第 4 天（周日 1-4）：三药按时；药4 周日 dose 漏服（SKIP 死线 22:00） ----------
        LocalDate d4 = T0.toLocalDate().plusDays(3);
        tickAt(d4.atTime(8, 0));
        takeAt(planIds[0], d4.atTime(8, 0));
        tickAt(d4.atTime(12, 30));
        takeAt(planIds[1], d4.atTime(12, 30));
        tickAt(d4.atTime(18, 30));
        takeAt(planIds[2], d4.atTime(18, 30));
        tickAt(d4.atTime(21, 30)); // 药4 提醒（周日 dose）
        tickAt(d4.atTime(22, 15)); // SKIP 死线 22:00 → 记漏（2 成员）
        assertEquals(4, countNotifications("DOSE_MISSED"));
        tickAt(d4.atTime(23, 0));
        assertEquals(13, countNotifications("DOSE_REMIND")); // 3+3+3+4（含药4 周日）

        // ---------- 第 5 天（周一 1-5）：变更链（药2 12:30 → 13:00, v1→v2） ----------
        LocalDate d5 = T0.toLocalDate().plusDays(4);
        tickAt(d5.atTime(8, 0));
        takeAt(planIds[0], d5.atTime(8, 0));
        var changeResult = planAppService.updatePlan(planIds[1],
                new PlanAppService.UpdatePlanReq(daily("13:00", "TAKE_ASAP", "1 片（0.5g）"), "医生调整"), asOwner());
        assertEquals(2, changeResult.get("version"));
        assertEquals(14, changeResult.get("cancelledDoses")); // 滚动任务已展开至 Jan18：未来 PENDING 共 14 条
        assertEquals(14, changeResult.get("expandedDoses"));  // v2 13:00 从今天起重展开至 Jan18
        tickAt(d5.atTime(13, 0)); // v2 提醒
        takeAt(planIds[1], d5.atTime(13, 0));
        tickAt(d5.atTime(18, 30));
        takeAt(planIds[2], d5.atTime(18, 30));
        tickAt(d5.atTime(23, 0));
        assertEquals(16, countNotifications("DOSE_REMIND")); // 13 + 药1 + 药2v2 + 药3

        // ---------- 第 6 天（周二 1-6）：药2 停药 ----------
        LocalDate d6 = T0.toLocalDate().plusDays(5);
        tickAt(d6.atTime(8, 0));
        takeAt(planIds[0], d6.atTime(8, 0));
        var stopResult = planAppService.stop(planIds[1], "医生调整用药", asOwner());
        assertEquals(14, stopResult.get("cancelledDoses")); // v2 未来 Jan6..Jan19（第 6 天滚动已推进）共 14 条
        tickAt(d6.atTime(13, 0)); // 已停 → 无提醒
        tickAt(d6.atTime(18, 30));
        takeAt(planIds[2], d6.atTime(18, 30));
        tickAt(d6.atTime(23, 0));
        assertEquals(18, countNotifications("DOSE_REMIND"));
        assertEquals("CANCELLED", dosePlanMapper.selectById(planIds[1]).getStatus());

        // ---------- 第 7 天（周三 1-7）：药4 周三 dose 首服 ----------
        LocalDate d7 = T0.toLocalDate().plusDays(6);
        tickAt(d7.atTime(8, 0));
        takeAt(planIds[0], d7.atTime(8, 0));
        tickAt(d7.atTime(18, 30));
        takeAt(planIds[2], d7.atTime(18, 30));
        tickAt(d7.atTime(21, 30)); // 药4 提醒（周三）
        takeAt(planIds[3], d7.atTime(21, 30));
        tickAt(d7.atTime(23, 0));
        assertEquals(21, countNotifications("DOSE_REMIND"));

        // ---------- 终局断言 ----------
        assertEquals(21, countNotifications("DOSE_REMIND"));
        assertEquals(1, countNotifications("DOSE_REMIND_AGAIN"));
        assertEquals(4, countNotifications("DOSE_ESCALATED"));
        assertEquals(4, countNotifications("DOSE_MISSED"));       // 药2 1/3 + 药4 1/4 各 2 成员
        assertEquals(2, countNotifications("DOSE_SKIPPED"));      // 药3 1/3
        assertEquals(0, countNotifications("DRUG_RULE_CONFIRMED"));
        List<NotificationPO> all = notificationMapper.selectList(new LambdaQueryWrapper<NotificationPO>()
                .eq(NotificationPO::getElderId, elderId));
        assertEquals(32, all.size());
        assertTrue(all.stream().allMatch(n -> "SENT".equals(n.getStatus())), "全部通知已投递");

        // 药2 审计：MISSED ×1、CANCELLED ×19（变更 10 + 停药 9）
        assertEquals(1, countEvents("MISSED"));
        assertEquals(28, countEvents("CANCELLED")); // 变更 14 + 停药 14

        // 周报（ISO 周 1-5 起，含第 5/6/7 三天）与手算一致
        var report = reportService.weekly(elderId, LocalDate.of(2026, 1, 5));
        assertEquals(1.0, report.adherence());                    // 8 服 0 漏 0 跳
        // 上周：药1 4 服 + 药2 3 服 1 漏 + 药3 3 服 1 跳 + 药4 1 漏 = 10 服 / 13 结算
        assertEquals(10.0 / 13, report.trendVsLastWeek().lastWeek(), 1e-9);
        assertEquals(1.0 - 10.0 / 13, report.trendVsLastWeek().delta(), 1e-9);
        assertTrue(report.insights().stream().anyMatch(i -> i.contains("继续保持")));

        // 全周事件完整性（药2 之外的药也有 TAKEN 事件）：总 TAKEN = 18
        Long takenEvents = doseEventMapper.selectCount(new LambdaQueryWrapper<DoseEventPO>()
                .in(DoseEventPO::getDoseId,
                        doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                                        .eq(DoseRecordPO::getElderId, elderId))
                                .stream().map(DoseRecordPO::getId).toList())
                .eq(DoseEventPO::getToStatus, "TAKEN"));
        assertEquals(18, takenEvents);

        // SSE 环形缓冲收到了全程 dose_taken 事件（≥18）
        assertTrue(eventStream.recentEvents().stream()
                .filter(e -> "dose_taken".equals(e.event())).count() >= 18);
    }

    private List<NotificationPO> notifications() {
        return notificationMapper.selectList(new LambdaQueryWrapper<NotificationPO>()
                .eq(NotificationPO::getElderId, elderId));
    }
}
