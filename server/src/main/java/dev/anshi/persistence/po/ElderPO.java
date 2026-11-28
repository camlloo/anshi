package dev.anshi.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** 长辈档案（M1 仅为滚动任务提供饭点时钟；档案 API 在 M3）。 */
@Data
@TableName("t_elder")
public class ElderPO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ownerUserId;
    private String name;
    private LocalDate birthday;
    /** JSON 字符串：{"breakfast":"07:30","lunch":"12:00","dinner":"18:30"}，转域对象见 family.MealClockCodec */
    private String mealClock;
    private LocalTime bedtime;
    private String settings;
    private LocalDateTime createdAt;
}
