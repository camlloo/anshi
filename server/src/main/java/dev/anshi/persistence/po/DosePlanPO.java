package dev.anshi.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 给药方案。spec 为 PLAN-DSL JSON 文本；改版 = 新 version（历史 dose 永不改动，I-2）。 */
@Data
@TableName("t_dose_plan")
public class DosePlanPO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long medicationId;
    private Long elderId;
    /** PLAN-DSL JSON（见 docs/PLAN-DSL.md） */
    private String spec;
    /** 锚定日：EVERY_N_DAYS 按它差值取模，永不隐式重锚 */
    private LocalDate anchorDate;
    private LocalDate endDate;
    private Integer version;
    private String status;
    private LocalDateTime createdAt;
}
