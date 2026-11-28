package dev.anshi.notify;

import dev.anshi.persistence.po.NotificationPO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 站内信渠道：投递流水本身就是要展示的内容，写入即送达。
 * 控制台的实时性由 SSE（DoseEventStream）补充承担。
 */
@Slf4j
@Component
public class InappChannel implements NotifyChannel {

    @Override
    public String channel() {
        return "INAPP";
    }

    @Override
    public boolean send(NotificationPO notification) {
        log.info("[站内信] elder={} {} : {}", notification.getElderId(),
                notification.getTemplateCode(), NotifyTemplates.text(notification.getTemplateCode()));
        return true;
    }
}
