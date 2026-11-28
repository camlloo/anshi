package dev.anshi.notify;

import dev.anshi.persistence.po.NotificationPO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * SMS 模拟渠道（红线：不做真短信通道）。只打日志即视为送达。
 * anshi.notify.sms-mock-fail=true 时模拟投递失败——供退避重试/死信链路测试注入故障。
 */
@Slf4j
@Component
public class SmsMockChannel implements NotifyChannel {

    private final boolean failMode;

    public SmsMockChannel(@Value("${anshi.notify.sms-mock-fail:false}") boolean failMode) {
        this.failMode = failMode;
    }

    @Override
    public String channel() {
        return "SMS";
    }

    @Override
    public boolean send(NotificationPO notification) {
        if (failMode) {
            log.warn("[SMS模拟] 注入故障：elder={} {} 投递失败", notification.getElderId(),
                    notification.getTemplateCode());
            throw new IllegalStateException("SMS mock failure (test injection)");
        }
        log.info("[SMS模拟] elder={} {} : {}", notification.getElderId(),
                notification.getTemplateCode(), NotifyTemplates.text(notification.getTemplateCode()));
        return true;
    }
}
