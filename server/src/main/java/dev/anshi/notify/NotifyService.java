package dev.anshi.notify;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import dev.anshi.persistence.mapper.NotificationMapper;
import dev.anshi.persistence.po.NotificationPO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 通知提交入口（只进"投递流水"，投递由 DeliveryJob 非异步执行）。
 * 幂等：dedup_key 唯一索引——同一业务事件无论被快通道/慢通道触发多少次，只落一条流水。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotifyService {

    private final NotificationMapper notificationMapper;
    private final Clock clock;

    /** @return true=新落流水；false=dedup 命中（此前已提交过），幂等跳过。 */
    public boolean submit(String dedupKey, Long elderId, String channel, String templateCode,
                          String bizType, Long bizId, Map<String, Object> payload) {
        NotificationPO row = new NotificationPO();
        row.setDedupKey(dedupKey);
        row.setElderId(elderId);
        row.setChannel(channel);
        row.setTemplateCode(templateCode);
        row.setBizType(bizType);
        row.setBizId(bizId);
        row.setPayload(payload == null ? null : Json.write(payload));
        row.setStatus("PENDING");
        row.setRetryCount(0);
        row.setCreatedAt(LocalDateTime.now(clock));
        try {
            notificationMapper.insert(row);
            log.debug("notification 提交: dedup={} {} {}", dedupKey, channel, templateCode);
            return true;
        } catch (DuplicateKeyException ignored) {
            return false;
        }
    }

    public boolean exists(String dedupKey) {
        return notificationMapper.selectCount(new LambdaQueryWrapper<NotificationPO>()
                .eq(NotificationPO::getDedupKey, dedupKey)) > 0;
    }

    /** DEAD 人工重发：原行留痕不动，新 dedup_key（后缀 :r{n}，n=第 n 次投递尝试）落新流水重新投递。
     *  同一死信行重复重发时后缀撞唯一键 → 兜底追加毫秒时间戳保证可重发。 */
    public Long resend(Long id) {
        NotificationPO dead = notificationMapper.selectById(id);
        if (dead == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        if (!"DEAD".equals(dead.getStatus())) {
            throw new BizException(ErrorCode.DOSE_ILLEGAL_TRANSITION, "只有 DEAD 状态支持人工重发");
        }
        String suffix = ":r" + (dead.getRetryCount() + 1);
        for (int attempt = 0; ; attempt++) {
            NotificationPO again = new NotificationPO();
            again.setDedupKey(dead.getDedupKey() + suffix
                    + (attempt == 0 ? "" : "-" + System.currentTimeMillis()));
            again.setElderId(dead.getElderId());
            again.setChannel(dead.getChannel());
            again.setTemplateCode(dead.getTemplateCode());
            again.setBizType(dead.getBizType());
            again.setBizId(dead.getBizId());
            again.setPayload(dead.getPayload());
            again.setStatus("PENDING");
            again.setRetryCount(0);
            again.setCreatedAt(LocalDateTime.now(clock));
            try {
                notificationMapper.insert(again);
                return again.getId();
            } catch (DuplicateKeyException e) {
                if (attempt > 0) {
                    throw e;
                }
                suffix = ":r" + (dead.getRetryCount() + 1); // 撞车后走带时间戳的兜底分支
            }
        }
    }

    /** 标记投递结果。 */
    public void markSent(Long id) {
        notificationMapper.update(null, new LambdaUpdateWrapper<NotificationPO>()
                .eq(NotificationPO::getId, id)
                .set(NotificationPO::getStatus, "SENT")
                .set(NotificationPO::getSentAt, LocalDateTime.now(clock)));
    }

    public void markFailed(NotificationPO row, LocalDateTime nextRetryAt, boolean dead) {
        notificationMapper.update(null, new LambdaUpdateWrapper<NotificationPO>()
                .eq(NotificationPO::getId, row.getId())
                .set(NotificationPO::getStatus, dead ? "DEAD" : "FAILED")
                .set(NotificationPO::getRetryCount, row.getRetryCount() + 1)
                .set(NotificationPO::getNextRetryAt, dead ? null : nextRetryAt));
    }
}
