package dev.anshi.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 通知投递流水（I-3 不丢不重）：dedup_key 唯一索引是投递幂等的根。 */
@Data
@TableName("t_notification")
public class NotificationPO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String dedupKey;
    private Long elderId;
    /** INAPP / SMS(模拟) */
    private String channel;
    private String templateCode;
    private String bizType;
    private Long bizId;
    /** JSON：收件人（to/userId）与模板参数 */
    private String payload;
    /** PENDING / SENT / FAILED / DEAD */
    private String status;
    private Integer retryCount;
    private LocalDateTime nextRetryAt;
    private LocalDateTime sentAt;
    private LocalDateTime createdAt;
}
