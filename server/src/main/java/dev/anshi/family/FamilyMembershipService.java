package dev.anshi.family;

import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import dev.anshi.persistence.mapper.FamilyMemberMapper;
import dev.anshi.persistence.po.FamilyMemberPO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 家庭组权限（M3 轻量版）：USER 令牌写操作必须是该长辈的家庭成员（OWNER/GUARDIAN）。
 * M4 周报里程碑再做更细的角色分级。
 */
@Service
@RequiredArgsConstructor
public class FamilyMembershipService {

    private final FamilyMemberMapper familyMemberMapper;

    public void assertMember(Long userId, Long elderId) {
        Long count = familyMemberMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<FamilyMemberPO>()
                .eq(FamilyMemberPO::getElderId, elderId)
                .eq(FamilyMemberPO::getUserId, userId));
        if (count == 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "不是该长辈的家庭成员");
        }
    }

    /** 管理性操作（邀请/移除成员）仅 OWNER 可执行（M4 权限收口）。 */
    public void assertOwner(Long userId, Long elderId) {
        assertMember(userId, elderId);
        FamilyMemberPO member = familyMemberMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<FamilyMemberPO>()
                .eq(FamilyMemberPO::getElderId, elderId)
                .eq(FamilyMemberPO::getUserId, userId));
        if (!"OWNER".equals(member.getRole())) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅档案创建者（OWNER）可执行该操作");
        }
    }
}
