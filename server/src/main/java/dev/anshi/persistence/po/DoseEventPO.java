package dev.anshi.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 状态机审计流（I-2 一切留痕）：任何状态迁移都写一条。 */
@Data
@TableName("t_dose_event")
public class DoseEventPO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long doseId;
    private String fromStatus;
    private String toStatus;
    /** ELDER / GUARDIAN / SCHEDULER / SYSTEM */
    private String actor;
    /** JSON：reason、操作者上下文等 */
    private String detail;
    private LocalDateTime createdAt;
}
