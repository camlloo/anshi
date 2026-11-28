package dev.anshi.notify;

import dev.anshi.persistence.po.NotificationPO;

/** 投递渠道抽象：send 返回 true=送达。实现必须幂等无害（重试会重复调用）。 */
public interface NotifyChannel {

    /** 渠道标识，对应 t_notification.channel（INAPP / SMS）。 */
    String channel();

    boolean send(NotificationPO notification);
}
