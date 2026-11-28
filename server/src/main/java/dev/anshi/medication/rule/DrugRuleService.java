package dev.anshi.medication.rule;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.persistence.mapper.DrugRuleMapper;
import dev.anshi.persistence.mapper.MedicationMapper;
import dev.anshi.persistence.po.DrugRulePO;
import dev.anshi.persistence.po.MedicationPO;
import dev.anshi.plan.model.PlanStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 配伍禁忌检查（手写规则库，demo 数据）。
 * 演示级匹配：药名"包含即命中"双向匹配——"苯磺酸氨氯地平片"命中规则药名"氨氯地平"。
 * 真实产品必须接入权威药物相互作用数据库（红线：本项目不做医疗建议）。
 */
@Service
@RequiredArgsConstructor
public class DrugRuleService {

    public record RuleHit(String ruleDrugA, String ruleDrugB, String againstDrug,
                          String severity, String advice) {
    }

    private final DrugRuleMapper drugRuleMapper;
    private final MedicationMapper medicationMapper;

    /** 新增药 vs 该长辈全部在服（ACTIVE）药的规则命中。 */
    public List<RuleHit> checkAgainstActiveMeds(Long elderId, String newMedName) {
        List<String> activeNames = medicationMapper.selectList(new LambdaQueryWrapper<MedicationPO>()
                        .eq(MedicationPO::getElderId, elderId)
                        .eq(MedicationPO::getStatus, PlanStatus.ACTIVE.name()))
                .stream().map(MedicationPO::getName).toList();
        return check(newMedName, activeNames);
    }

    public List<RuleHit> check(String newMedName, List<String> existingNames) {
        List<DrugRulePO> rules = drugRuleMapper.selectList(null);
        List<RuleHit> hits = new ArrayList<>();
        for (DrugRulePO rule : rules) {
            String a = rule.getDrugA();
            String b = rule.getDrugB();
            for (String existing : existingNames) {
                if (matches(newMedName, a) && matches(existing, b)) {
                    hits.add(new RuleHit(a, b, existing, rule.getSeverity(), rule.getAdvice()));
                } else if (matches(newMedName, b) && matches(existing, a)) {
                    hits.add(new RuleHit(a, b, existing, rule.getSeverity(), rule.getAdvice()));
                }
            }
        }
        return hits;
    }

    private static boolean matches(String medName, String ruleDrug) {
        return medName != null && medName.contains(ruleDrug);
    }
}
