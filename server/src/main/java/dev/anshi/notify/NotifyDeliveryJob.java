package dev.anshi.notify;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.persistence.mapper.NotificationMapper;
import dev.anshi.persistence.po.NotificationPO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 投递执行器：扫 PENDING/FAILED 且到期的流水 → 渠道发送 → SENT；
 * 失败退避重试（1/2/4/8/16 分钟），超过 MAX_RETRY 转 DEAD 等待人工重发。
 * @Scheduled 触发在 config.SchedulerTriggers。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotifyDeliveryJob {

    public static final int MAX_RETRY = 5;

    private final NotificationMapper notificationMapper;
    private final List<NotifyChannel> channels;
    private final NotifyService notifyService;
    private final Clock clock;

    public int runOnce() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<NotificationPO> due = notificationMapper.selectList(new LambdaQueryWrapper<NotificationPO>()
                .in(NotificationPO::getStatus, "PENDING", "FAILED")
                .and(w -> w.isNull(NotificationPO::getNextRetryAt)
                        .or().le(NotificationPO::getNextRetryAt, now))
                .orderByAsc(NotificationPO::getId)
                .last("limit 100"));
        int delivered = 0;
        for (NotificationPO row : due) {
            if (deliver(row, now)) {
                delivered++;
            }
        }
        return delivered;
    }

    private boolean deliver(NotificationPO row, LocalDateTime now) {
        NotifyChannel channel = channels.stream()
                .filter(c -> c.channel().equals(row.getChannel()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("未知渠道: " + row.getChannel()));
        try {
            boolean ok = channel.send(row);
            if (ok) {
                notifyService.markSent(row.getId());
                return true;
            }
            markRetry(row, now);
        } catch (Exception e) {
            log.warn("通知投递失败 id={} {} : {}", row.getId(), row.getChannel(), e.getMessage());
            markRetry(row, now);
        }
        return false;
    }

    private void markRetry(NotificationPO row, LocalDateTime now) {
        int nextCount = row.getRetryCount() + 1;
        boolean dead = nextCount >= MAX_RETRY;
        // 退避：第 n 次失败后 2^(n-1) 分钟（1/2/4/8/16）
        LocalDateTime nextRetryAt = now.plus(Duration.ofMinutes(1L << (nextCount - 1)));
        notifyService.markFailed(row, nextRetryAt, dead);
        if (dead) {
            log.error("通知 {} 进入死信（重试 {} 次）", row.getId(), nextCount);
        }
    }
}
