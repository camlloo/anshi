package dev.anshi.family;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import dev.anshi.family.dto.ElderDto.ElderView;
import dev.anshi.family.dto.ElderDto.MealClockReq;
import dev.anshi.family.support.MealClockCodec;
import dev.anshi.notify.Json;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.mapper.FamilyMemberMapper;
import dev.anshi.persistence.mapper.UserMapper;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.persistence.po.FamilyMemberPO;
import dev.anshi.persistence.po.UserPO;
import dev.anshi.plan.model.MealClock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 长辈档案（API.md family 段）：建档案自动成为 OWNER；"我监护的"按家庭成员表反查。
 * 饭点修改只影响未展开的 dose——由物化器的"已展开天跳过"保证（M1）。
 */
@Service
@RequiredArgsConstructor
public class ElderService {

    private final ElderMapper elderMapper;
    private final FamilyMemberMapper familyMemberMapper;
    private final UserMapper userMapper;
    private final Clock clock;

    @Transactional
    public Long create(Long ownerUserId, String name, LocalDate birthday,
                       MealClockReq mealClock, LocalTime bedtime) {
        ElderPO elder = new ElderPO();
        elder.setOwnerUserId(ownerUserId);
        elder.setName(name);
        elder.setBirthday(birthday);
        elder.setMealClock(mealClockJson(mealClock));
        elder.setBedtime(bedtime == null ? MealClock.DEFAULT_BEDTIME : bedtime);
        elder.setCreatedAt(LocalDateTime.now(clock));
        elderMapper.insert(elder);

        FamilyMemberPO owner = new FamilyMemberPO();
        owner.setElderId(elder.getId());
        owner.setUserId(ownerUserId);
        owner.setRole("OWNER");
        owner.setCreatedAt(LocalDateTime.now(clock));
        familyMemberMapper.insert(owner);
        return elder.getId();
    }

    /** 我监护的长辈（OWNER/GUARDIAN 都算）。 */
    public List<ElderView> listMine(Long userId) {
        List<Long> elderIds = familyMemberMapper.selectList(new LambdaQueryWrapper<FamilyMemberPO>()
                        .eq(FamilyMemberPO::getUserId, userId))
                .stream().map(FamilyMemberPO::getElderId).toList();
        if (elderIds.isEmpty()) {
            return List.of();
        }
        Map<Long, String> roleByElder = new LinkedHashMap<>();
        familyMemberMapper.selectList(new LambdaQueryWrapper<FamilyMemberPO>()
                        .eq(FamilyMemberPO::getUserId, userId))
                .forEach(m -> roleByElder.put(m.getElderId(), m.getRole()));
        return elderMapper.selectList(new LambdaQueryWrapper<ElderPO>()
                        .in(ElderPO::getId, elderIds)
                        .orderByAsc(ElderPO::getId))
                .stream().map(e -> toView(e, roleByElder.get(e.getId()))).toList();
    }

    public ElderView get(Long elderId, String requesterRole) {
        return toView(mustFind(elderId), requesterRole);
    }

    @Transactional
    public void update(Long elderId, String name, LocalDate birthday,
                       MealClockReq mealClock, LocalTime bedtime) {
        ElderPO elder = mustFind(elderId);
        if (name != null) {
            elder.setName(name);
        }
        if (birthday != null) {
            elder.setBirthday(birthday);
        }
        if (mealClock != null) {
            elder.setMealClock(mergedMealClockJson(elder.getMealClock(), mealClock));
        }
        if (bedtime != null) {
            elder.setBedtime(bedtime);
        }
        elderMapper.updateById(elder);
    }

    /** 邀请监护人：按手机号找到已注册用户 → 记 GUARDIAN。未注册返回 404（真实产品发短信邀请）。 */
    @Transactional
    public Long inviteGuardian(Long elderId, String phone) {
        UserPO invitee = userMapper.selectOne(new LambdaQueryWrapper<UserPO>()
                .eq(UserPO::getPhone, phone));
        if (invitee == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "该手机号尚未注册，请对方先注册再邀请");
        }
        Long exists = familyMemberMapper.selectCount(new LambdaQueryWrapper<FamilyMemberPO>()
                .eq(FamilyMemberPO::getElderId, elderId)
                .eq(FamilyMemberPO::getUserId, invitee.getId()));
        if (exists > 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "该用户已是家庭成员");
        }
        FamilyMemberPO member = new FamilyMemberPO();
        member.setElderId(elderId);
        member.setUserId(invitee.getId());
        member.setRole("GUARDIAN");
        member.setCreatedAt(LocalDateTime.now(clock));
        familyMemberMapper.insert(member);
        return invitee.getId();
    }

    /** OWNER 移除家庭成员（OWNER 本身不可移除，档案归属稳定）。 */
    public void removeMember(Long elderId, Long memberUserId) {
        FamilyMemberPO member = familyMemberMapper.selectOne(new LambdaQueryWrapper<FamilyMemberPO>()
                .eq(FamilyMemberPO::getElderId, elderId)
                .eq(FamilyMemberPO::getUserId, memberUserId));
        if (member == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        if ("OWNER".equals(member.getRole())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "档案创建者不可被移除");
        }
        familyMemberMapper.deleteById(member.getId());
    }

    /** 家庭成员列表（含账号信息）。 */
    public List<Map<String, Object>> listMembers(Long elderId) {
        List<FamilyMemberPO> members = familyMemberMapper.selectList(new LambdaQueryWrapper<FamilyMemberPO>()
                .eq(FamilyMemberPO::getElderId, elderId)
                .orderByAsc(FamilyMemberPO::getId));
        List<Long> userIds = members.stream().map(FamilyMemberPO::getUserId).toList();
        Map<Long, UserPO> users = userIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(java.util.stream.Collectors.toMap(UserPO::getId, u -> u));
        return members.stream().map(m -> {
            UserPO user = users.get(m.getUserId());
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("userId", m.getUserId());
            view.put("role", m.getRole());
            view.put("username", user == null ? null : user.getUsername());
            view.put("phone", user == null ? null : user.getPhone());
            return view;
        }).toList();
    }

    public String roleOf(Long userId, Long elderId) {
        FamilyMemberPO member = familyMemberMapper.selectOne(new LambdaQueryWrapper<FamilyMemberPO>()
                .eq(FamilyMemberPO::getElderId, elderId)
                .eq(FamilyMemberPO::getUserId, userId));
        return member == null ? null : member.getRole();
    }

    public ElderPO mustFind(Long elderId) {
        ElderPO elder = elderMapper.selectById(elderId);
        if (elder == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        return elder;
    }

    private ElderView toView(ElderPO elder, String role) {
        Map<String, String> mealClock = new LinkedHashMap<>();
        MealClock domain = MealClockCodec.from(elder.getMealClock(), elder.getBedtime());
        mealClock.put("breakfast", domain.breakfast().toString());
        mealClock.put("lunch", domain.lunch().toString());
        mealClock.put("dinner", domain.dinner().toString());
        return new ElderView(elder.getId(), elder.getName(), elder.getBirthday(),
                mealClock, elder.getBedtime(), role);
    }

    /** 创建：饭点时钟规范化落库（未提供的餐点写默认值，DB 里始终是完整 JSON）。 */
    private static String mealClockJson(MealClockReq req) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("breakfast", MealClock.DEFAULT_BREAKFAST.toString());
        map.put("lunch", MealClock.DEFAULT_LUNCH.toString());
        map.put("dinner", MealClock.DEFAULT_DINNER.toString());
        if (req != null) {
            if (req.breakfast() != null) {
                map.put("breakfast", req.breakfast());
            }
            if (req.lunch() != null) {
                map.put("lunch", req.lunch());
            }
            if (req.dinner() != null) {
                map.put("dinner", req.dinner());
            }
        }
        return Json.write(map);
    }

    /** 更新：显式提供的餐点覆盖旧值，未提供的保留原值（部分更新语义）。 */
    private String mergedMealClockJson(String existingJson, MealClockReq req) {
        MealClock existing = MealClockCodec.from(existingJson, null);
        Map<String, String> map = new LinkedHashMap<>();
        map.put("breakfast", existing.breakfast().toString());
        map.put("lunch", existing.lunch().toString());
        map.put("dinner", existing.dinner().toString());
        if (req != null) {
            if (req.breakfast() != null) {
                map.put("breakfast", req.breakfast());
            }
            if (req.lunch() != null) {
                map.put("lunch", req.lunch());
            }
            if (req.dinner() != null) {
                map.put("dinner", req.dinner());
            }
        }
        return Json.write(map);
    }
}
