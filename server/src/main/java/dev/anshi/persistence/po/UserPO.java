package dev.anshi.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 监督者账号（长辈走配对码短令牌，不建 user 记录——见 DEVELOPMENT §5）。 */
@Data
@TableName("t_user")
public class UserPO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String username;
    private String phone;
    private String passwordHash;
    private LocalDateTime createdAt;
}
