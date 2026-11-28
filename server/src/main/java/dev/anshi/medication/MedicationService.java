package dev.anshi.medication;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import dev.anshi.family.FamilyMembershipService;
import dev.anshi.medication.dto.MedicationDto.CreateResult;
import dev.anshi.medication.dto.MedicationDto.CreateReq;
import dev.anshi.medication.dto.MedicationDto.MedicationView;
import dev.anshi.medication.dto.MedicationDto.WarningView;
import dev.anshi.medication.intake.IntakeService;
import dev.anshi.medication.intake.MedicationDraft;
import dev.anshi.medication.model.MedicationStatus;
import dev.anshi.medication.rule.DrugRuleService;
import dev.anshi.notify.NotifyService;
import dev.anshi.persistence.mapper.MedicationMapper;
import dev.anshi.persistence.po.MedicationPO;
import dev.anshi.security.JwtService.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 药品建档（API.md medication 段）：手动 或 确认草稿（I-1 第三道闸：人做决定）。
 * 激活前跑禁忌规则库 → 命中返回 2103 {warnings}，需 confirmWarnings=true 二次提交；确认后留痕（INAPP 流水）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MedicationService {

    private final MedicationMapper medicationMapper;
    private final DrugRuleService drugRuleService;
    private final FamilyMembershipService membershipService;
    private final IntakeService intakeService;
    private final NotifyService notifyService;
    private final Clock clock;

    @Transactional
    public CreateResult create(Long elderId, CreateReq req, AuthPrincipal principal) {
        membershipService.assertMember(principal.userId(), elderId);

        // I-1：草稿只是建议，显式字段永远覆盖草稿字段（人做决定）
        String name = req.name();
        String spec = req.spec();
        String imageUrl = req.imageUrl();
        String source = "MANUAL";
        if (req.draftId() != null && !req.draftId().isBlank()) {
            MedicationDraft draft = intakeService.loadDraft(req.draftId());
            if (name == null || name.isBlank()) {
                name = draft.name();
            }
            if (spec == null || spec.isBlank()) {
                spec = draft.spec();
            }
            source = "SCAN";
        }
        if (name == null || name.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "药品名必填（手动填写或来自草稿）");
        }

        // 禁忌规则库：新增药 vs 在服药，命中 → 2103 二次确认
        List<DrugRuleService.RuleHit> hits = drugRuleService.checkAgainstActiveMeds(elderId, name);
        if (!hits.isEmpty() && !req.confirmWarnings()) {
            List<Map<String, Object>> warnings = hits.stream().map(this::toWarningMap).toList();
            throw new BizException(ErrorCode.PLAN_WARNING_NEED_CONFIRM,
                    Map.of("warnings", warnings));
        }

        MedicationPO med = new MedicationPO();
        med.setElderId(elderId);
        med.setName(name);
        med.setSpec(spec);
        med.setImageUrl(imageUrl);
        med.setSource(source);
        med.setStatus(MedicationStatus.ACTIVE.name());
        med.setCreatedAt(LocalDateTime.now(clock));
        medicationMapper.insert(med);

        // 留痕：确认过警示的建档在家庭消息中心留审计（dedup 按药品 id，天然唯一）
        if (!hits.isEmpty()) {
            notifyService.submit("drug-rule:" + med.getId(),
                    elderId, "INAPP", "DRUG_RULE_CONFIRMED", "DRUG_RULE", med.getId(),
                    Map.of("medication", name,
                            "warnings", hits.stream().map(this::toWarningMap).toList(),
                            "confirmedBy", principal.isElder() ? "elder" : "user:" + principal.userId()));
        }

        // 闸3 收尾：草稿确认即销毁（草稿是 AI 建议，确认后不可重复使用）
        if (req.draftId() != null && !req.draftId().isBlank()) {
            intakeService.discardDraft(req.draftId());
        }

        List<WarningView> confirmed = hits.stream()
                .map(h -> new WarningView(h.againstDrug(), h.severity(), h.advice()))
                .toList();
        return new CreateResult(med.getId(), confirmed);
    }

    public List<MedicationView> list(Long elderId, AuthPrincipal principal) {
        membershipService.assertMember(principal.userId(), elderId);
        return medicationMapper.selectList(new LambdaQueryWrapper<MedicationPO>()
                        .eq(MedicationPO::getElderId, elderId)
                        .orderByDesc(MedicationPO::getId))
                .stream().map(m -> new MedicationView(m.getId(), m.getName(), m.getSpec(),
                        m.getImageUrl(), m.getSource(), m.getStatus()))
                .toList();
    }

    public MedicationPO mustFind(Long medicationId) {
        MedicationPO med = medicationMapper.selectById(medicationId);
        if (med == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        return med;
    }

    private Map<String, Object> toWarningMap(DrugRuleService.RuleHit hit) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("rule", hit.ruleDrugA() + " × " + hit.ruleDrugB());
        map.put("severity", hit.severity());
        map.put("advice", hit.advice());
        map.put("againstDrug", hit.againstDrug());
        return map;
    }
}
