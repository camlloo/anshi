package dev.anshi.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 药品实例（M3 建档）。spec/doseText 等展示文本不入数值列（剂量只做展示文本，规避医疗风险）。 */
@Data
@TableName("t_medication")
public class MedicationPO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long elderId;
    private String name;
    /** 规格文本，如 5mg×14片/盒 */
    private String spec;
    private String imageUrl;
    /** MANUAL / SCAN（拍照建档） */
    private String source;
    /** ACTIVE / EXPIRED / STOPPED */
    private String status;
    private LocalDateTime createdAt;
}
