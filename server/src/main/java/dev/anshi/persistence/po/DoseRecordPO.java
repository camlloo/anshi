package dev.anshi.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 物化服药单：每一颗药都是一条记录（I-2）。unique(plan_id, planned_at) 是幂等重生成的根。 */
@Data
@TableName("t_dose_record")
public class DoseRecordPO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long planId;
    private Integer planVersion;
    private Long elderId;
    private LocalDateTime plannedAt;
    /** 展示文本快照（taper 分段每天可能不同） */
    private String doseText;
    /** 物化时的漏服策略快照 */
    private String missPolicy;
    /** PENDING / TAKEN / SKIPPED / MISSED / CANCELLED（状态机见 M2） */
    private String status;
    /** 0 无 / 1 已再催(T+30min) / 2 已升级家人(T+2h) */
    private Integer escalationStage;
    private LocalDateTime takenAt;
    private String skipReason;
    private LocalDateTime createdAt;
}
