package dev.anshi.notify.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import dev.anshi.common.Result;
import dev.anshi.notify.NotifyService;
import dev.anshi.persistence.mapper.NotificationMapper;
import dev.anshi.persistence.po.NotificationPO;
import dev.anshi.security.JwtService.AuthPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 投递流水查询 + DEAD 人工重发（API.md notify 段）。 */
@RestController
@RequestMapping("/api/notifications")
public class NotifyController {

    private final NotificationMapper notificationMapper;
    private final NotifyService notifyService;

    public NotifyController(NotificationMapper notificationMapper, NotifyService notifyService) {
        this.notificationMapper = notificationMapper;
        this.notifyService = notifyService;
    }

    @GetMapping
    public Result<Page<NotificationPO>> list(
            @RequestParam Long elderId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @AuthenticationPrincipal AuthPrincipal principal) {
        // 长辈令牌只能看自己的流水
        if (principal.isElder() && !principal.elderId().equals(elderId)) {
            throw new dev.anshi.common.BizException(dev.anshi.common.ErrorCode.ELDER_TOKEN_CROSS_PROFILE);
        }
        Page<NotificationPO> result = notificationMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<NotificationPO>()
                        .eq(NotificationPO::getElderId, elderId)
                        .eq(status != null, NotificationPO::getStatus, status)
                        .orderByDesc(NotificationPO::getId));
        return Result.ok(result);
    }

    /** DEAD 死信人工重发：新 dedup_key 后缀落新流水。 */
    @PostMapping("/{id}/resend")
    public Result<?> resend(@PathVariable Long id) {
        return Result.ok(java.util.Map.of("notificationId", notifyService.resend(id)));
    }
}
