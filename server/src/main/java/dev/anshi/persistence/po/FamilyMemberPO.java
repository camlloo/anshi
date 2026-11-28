package dev.anshi.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 一 elder 多监护人（role: OWNER / GUARDIAN）。 */
@Data
@TableName("t_family_member")
public class FamilyMemberPO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long elderId;
    private Long userId;
    private String role;
    private LocalDateTime createdAt;
}
