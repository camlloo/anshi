package dev.anshi.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 手写交互/禁忌规则库（demo 数据见 Flyway V2）。 */
@Data
@TableName("t_drug_rule")
public class DrugRulePO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String drugA;
    private String drugB;
    /** WARN / DANGER */
    private String severity;
    private String advice;
    private LocalDateTime createdAt;
}
