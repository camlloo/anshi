package dev.anshi.dose;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.config.ClockConfig;
import dev.anshi.config.VirtualClock;
import dev.anshi.dose.dto.DoseDto.OperationResult;
import dev.anshi.dose.DoseService;
import dev.anshi.family.support.MealClockCodec;
import dev.anshi.notify.DoseEventStream;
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
import dev.anshi.plan.model.PlanStatus;
import dev.anshi.security.JwtService.AuthPrincipal;
import dev.anshi.security.JwtService.TokenType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * M2 时间旅行剧本基座：虚拟时钟 + 真实 MySQL/Redis。
 * 每个用例把虚拟时钟拨回 2026-01-01T08:00、清空延迟队列，物化"今天 08:00 恰好一剂"，
 * 断言通知与状态序列逐条精确匹配。类级事务回滚 DB；Redis 不入事务，手工清理。
 */
@SpringBootTest(properties = {
        "anshi.clock.mode=virtual",
        // 关闭真实墙钟的后台调度：时间旅行测试完全手动驱动 runOnce()，否则调度线程会在
        // 断言间隙于测试事务之外提前执行任务，破坏"逐条精确匹配"
        "anshi.scheduler.enabled=false"})
@Transactional
abstract class AbstractDosePlayTest {

    protected static final LocalDateTime T0 = LocalDateTime.of(2026, 1, 1, 8, 0);
    protected static final String MEAL_CLOCK = "{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:30\"}";

    @Autowired protected DoseMaterializer materializer;
    @Autowired protected DoseService doseService;
    @Autowired protected ElderMapper elderMapper;
    @Autowired protected FamilyMemberMapper familyMemberMapper;
    @Autowired protected DosePlanMapper dosePlanMapper;
    @Autowired protected DoseRecordMapper doseRecordMapper;
    @Autowired protected DoseEventMapper doseEventMapper;
    @Autowired protected NotificationMapper notificationMapper;
    @Autowired protected NotifyDeliveryJob deliveryJob;
    @Autowired protected DelayQueueTicker ticker;
    @Autowired protected DoseEventStream eventStream;
    @Autowired protected StringRedisTemplate redis;
    @Autowired protected Clock clock;

    protected VirtualClock virtualClock;
    protected ElderPO elder;
    protected DosePlanPO plan;
    protected Long doseId;

    /** 剧本可覆写漏服策略（默认 TAKE_ASAP）。 */
    protected String missPolicy() {
        return "TAKE_ASAP";
    }

    @BeforeEach
    void setUpPlay() {
        virtualClock = (VirtualClock) clock;
        virtualClock.setTo(T0.atZone(ClockConfig.ZONE).toInstant());
        redis.delete(TaskRegistrar.KEY); // Redis 不参与事务回滚

        elder = new ElderPO();
        elder.setOwnerUserId(1L);
        elder.setName("剧本奶奶");
        elder.setMealClock(MEAL_CLOCK);
        elder.setBedtime(LocalTime.of(22, 0));
        elder.setCreatedAt(LocalDateTime.now(clock));
        elderMapper.insert(elder);

        // 两位家庭成员（OWNER+GUARDIAN）接收升级/漏服通知
        for (long uid : new long[]{1L, 2L}) {
            FamilyMemberPO member = new FamilyMemberPO();
            member.setElderId(elder.getId());
            member.setUserId(uid);
            member.setRole(uid == 1 ? "OWNER" : "GUARDIAN");
            member.setCreatedAt(LocalDateTime.now(clock));
            familyMemberMapper.insert(member);
        }

        plan = new DosePlanPO();
        plan.setMedicationId(1L);
        plan.setElderId(elder.getId());
        plan.setSpec(dailySpec());
        plan.setAnchorDate(LocalDate.now(clock));
        plan.setVersion(1);
        plan.setStatus(PlanStatus.ACTIVE.name());
        plan.setCreatedAt(LocalDateTime.now(clock));
        dosePlanMapper.insert(plan);

        // 只物化今天一剂（08:00），剧本断言"逐条精确"
        materializer.materialize(plan, LocalDate.now(clock), LocalDate.now(clock),
                MealClockCodec.from(MEAL_CLOCK, elder.getBedtime()));
        DoseRecordPO dose = doseRecordMapper.selectOne(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, plan.getId()));
        doseId = dose.getId();
    }

    @AfterEach
    void cleanRedis() {
        redis.delete(TaskRegistrar.KEY);
    }

    protected String dailySpec() {
        return """
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "course":{"days":30},
                 "missPolicy":"%s","doseText":"1 片"}""".formatted(missPolicy());
    }

    protected void advanceMinutes(int minutes) {
        virtualClock.advance(java.time.Duration.ofMinutes(minutes));
    }

    protected AuthPrincipal elderToken() {
        return new AuthPrincipal(null, elder.getId(), TokenType.ELDER);
    }

    protected DoseRecordPO doseRow() {
        return doseRecordMapper.selectById(doseId);
    }

    /** 全部通知流水（id 升序 = 提交顺序，可精确断言序列）。按 elder 过滤，隔离历史泄漏行。 */
    protected List<NotificationPO> notifications() {
        return notificationMapper.selectList(new LambdaQueryWrapper<NotificationPO>()
                .eq(NotificationPO::getElderId, elder.getId())
                .orderByAsc(NotificationPO::getId));
    }

    protected List<String> notificationSeq() {
        return notifications().stream().map(NotificationPO::getTemplateCode).toList();
    }

    protected List<DoseEventPO> events() {
        return doseEventMapper.selectList(new LambdaQueryWrapper<DoseEventPO>()
                .eq(DoseEventPO::getDoseId, doseId)
                .orderByAsc(DoseEventPO::getId));
    }

    /** SSE 事件序列：环形缓冲是 singleton 状态（不随事务回滚），按当前 doseId 过滤隔离。 */
    protected List<String> sseSeq() {
        return eventStream.recentEvents().stream()
                .filter(e -> e.payload() instanceof DoseEventStream.DosePayload p
                        && p.doseId().equals(doseId))
                .map(DoseEventStream.RecordedEvent::event)
                .toList();
    }

    protected OperationResult takeByElder() {
        return doseService.take(doseId, elderToken());
    }
}
