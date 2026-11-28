package dev.anshi.notify;

import dev.anshi.config.VirtualClock;
import dev.anshi.persistence.mapper.NotificationMapper;
import dev.anshi.persistence.po.NotificationPO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * notify 管道：dedup 幂等 / 正常投递 / 退避重试 → 死信 / 人工重发。
 * SMS 渠道注入故障（anshi.notify.sms-mock-fail=true）驱动重试链路。
 */
@SpringBootTest(properties = {
        "anshi.clock.mode=virtual",
        "anshi.notify.sms-mock-fail=true",
        "anshi.scheduler.enabled=false"})
@Transactional
class NotifyPipelineTests {

    @Autowired NotifyService notifyService;
    @Autowired NotifyDeliveryJob deliveryJob;
    @Autowired NotificationMapper notificationMapper;
    @Autowired Clock clock;

    private VirtualClock vclock() {
        return (VirtualClock) clock;
    }

    private Long submitSms() {
        notifyService.submit("test:dedup:sms", 9L, "SMS", "DOSE_REMIND", "DOSE", 1L,
                Map.of("to", "ELDER"));
        return notificationMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<NotificationPO>()
                        .eq(NotificationPO::getDedupKey, "test:dedup:sms"))
                .get(0).getId();
    }

    @Test
    void duplicateSubmitIsIdempotent() {
        assertTrue(notifyService.submit("test:dedup:1", 9L, "INAPP", "DOSE_REMIND", "DOSE", 1L, Map.of()));
        assertFalse2(notifyService.submit("test:dedup:1", 9L, "INAPP", "DOSE_REMIND", "DOSE", 1L, Map.of()));
        // 只落一条（按 elder 过滤，隔离历史泄漏行）
        assertEquals(1, notificationMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<NotificationPO>()
                .eq(NotificationPO::getElderId, 9L)).size());
    }

    private void assertFalse2(boolean value) {
        org.junit.jupiter.api.Assertions.assertFalse(value, "重复 dedup 应返回 false（幂等跳过）");
    }

    @Test
    void inappDeliveredOnFirstRun() {
        notifyService.submit("test:dedup:inapp", 9L, "INAPP", "DOSE_REMIND", "DOSE", 1L, Map.of());
        assertEquals(1, deliveryJob.runOnce());
        NotificationPO row = all().get(0);
        assertEquals("SENT", row.getStatus());
        assertNotNull(row.getSentAt());
    }

    @Test
    void smsFailsThenRetriesWithBackoffUntilDead() {
        Long id = submitSms();

        // 第 1 次投递失败 → FAILED，1 分钟后重试
        assertEquals(0, deliveryJob.runOnce());
        NotificationPO row = byId(id);
        assertEquals("FAILED", row.getStatus());
        assertEquals(1, row.getRetryCount());
        assertNotNull(row.getNextRetryAt());

        // 未到重试时间：不投递
        assertEquals(0, deliveryJob.runOnce());

        // 退避序列 1/2/4/8/16 分钟，第 5 次失败转 DEAD
        long[] backoffs = {1, 2, 4, 8};
        for (int i = 0; i < backoffs.length; i++) {
            vclock().advance(java.time.Duration.ofMinutes(backoffs[i]));
            assertEquals(0, deliveryJob.runOnce(), "第 " + (i + 2) + " 次失败");
            assertEquals(i + 2, byId(id).getRetryCount());
        }
        vclock().advance(java.time.Duration.ofMinutes(16));
        assertEquals(0, deliveryJob.runOnce());
        assertEquals("DEAD", byId(id).getStatus());
        assertEquals(5, byId(id).getRetryCount());
        assertEquals(0, deliveryJob.runOnce(), "DEAD 不再自动投递");
    }

    @Test
    void deadCanBeResendWithNewDedupKey() {
        Long id = submitSms();
        // 快进到死信
        long[] backoffs = {1, 2, 4, 8, 16};
        for (long b : backoffs) {
            vclock().advance(java.time.Duration.ofMinutes(b));
            deliveryJob.runOnce();
        }
        assertEquals("DEAD", byId(id).getStatus());

        Long newId = notifyService.resend(id);
        NotificationPO again = byId(newId);
        assertEquals("PENDING", again.getStatus());
        // 后缀 = :r{retryCount+1}：死信时已重试 5 次 → 第 6 次尝试
        assertEquals("test:dedup:sms:r6", again.getDedupKey());
        assertEquals("DEAD", byId(id).getStatus(), "原死信行留痕不动");

        // SMS mock 仍处于故障模式 → 新流水也会失败（此处只验证 resend 产生了新的 PENDING 投递）
        assertEquals(0, deliveryJob.runOnce());
        assertEquals("FAILED", byId(newId).getStatus());
    }

    private List<NotificationPO> all() {
        return notificationMapper.selectList(null);
    }

    private NotificationPO byId(Long id) {
        return notificationMapper.selectById(id);
    }
}
