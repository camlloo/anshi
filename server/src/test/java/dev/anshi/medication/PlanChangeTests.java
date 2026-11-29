package dev.anshi.medication;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.persistence.mapper.DoseEventMapper;
import dev.anshi.persistence.mapper.DosePlanMapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.mapper.FamilyMemberMapper;
import dev.anshi.persistence.mapper.MedicationMapper;
import dev.anshi.persistence.po.DoseEventPO;
import dev.anshi.persistence.po.DosePlanPO;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.persistence.po.FamilyMemberPO;
import dev.anshi.persistence.po.MedicationPO;
import dev.anshi.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 变更链（PLAN-DSL §6）：PUT /plans/{id} → version+1 重生成 + 旧版本未来 dose CANCELLED 留事件；
 * 同 plannedAt 场景走"重开"路径（CANCELLED→PENDING 仅限 SYSTEM，事件流完整留痕）。
 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
@AutoConfigureMockMvc
@Transactional
class PlanChangeTests {

    @Autowired MockMvc mockMvc;
    @Autowired JwtService jwtService;
    @Autowired ElderMapper elderMapper;
    @Autowired FamilyMemberMapper familyMemberMapper;
    @Autowired MedicationMapper medicationMapper;
    @Autowired DosePlanMapper dosePlanMapper;
    @Autowired DoseRecordMapper doseRecordMapper;
    @Autowired DoseEventMapper doseEventMapper;

    private Long medicationId;
    private String token;

    @BeforeEach
    void seed() {
        ElderPO elder = new ElderPO();
        elder.setOwnerUserId(1L);
        elder.setName("变更奶奶");
        elder.setMealClock("{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:30\"}");
        elder.setBedtime(LocalTime.of(22, 0));
        elder.setCreatedAt(LocalDateTime.now());
        elderMapper.insert(elder);

        FamilyMemberPO member = new FamilyMemberPO();
        member.setElderId(elder.getId());
        member.setUserId(1L);
        member.setRole("OWNER");
        familyMemberMapper.insert(member);

        MedicationPO med = new MedicationPO();
        med.setElderId(elder.getId());
        med.setName("氨氯地平片");
        med.setSource("MANUAL");
        med.setStatus("ACTIVE");
        med.setCreatedAt(LocalDateTime.now());
        medicationMapper.insert(med);
        medicationId = med.getId();

        token = jwtService.issueUserToken(1L);
    }

    private String dailySpec(String time) {
        String spec = """
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"%s"}],
                 "course":{"days":30},
                 "missPolicy":"TAKE_ASAP","doseText":"1 片"}""".formatted(time);
        // 嵌入外层 JSON
        return "{\"spec\":" + "\"" + spec.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "") + "\"}";
    }

    private long createPlan(String time) throws Exception {
        String resp = mockMvc.perform(post("/api/medications/{id}/plans", medicationId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(dailySpec(time)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return ((Number) com.jayway.jsonpath.JsonPath.read(resp, "$.data.planId")).longValue();
    }

    /** JSON 字符串字面量转义后嵌入外层 JSON body。 */
    private static String quoted(String json) {
        return "\"" + json.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "") + "\"";
    }

    private long pendingCount(Long planId) {
        return doseRecordMapper.selectCount(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planId)
                .eq(DoseRecordPO::getStatus, "PENDING"));
    }

    @Test
    void updatePlanGeneratesNewVersionAndCancelsOld() throws Exception {
        long planId = createPlan("23:58");   // v1：每天 23:58，14 条
        assertEquals(14, pendingCount(planId));

        // 变更为每天 23:59
        mockMvc.perform(put("/api/plans/{id}", planId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(dailySpec("23:59")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.cancelledDoses").value(14))
                .andExpect(jsonPath("$.data.expandedDoses").value(14));

        DosePlanPO plan = dosePlanMapper.selectById(planId);
        assertEquals(2, plan.getVersion());
        assertTrue(plan.getSpec().contains("23:59"));

        // 旧 23:58 行全部 CANCELLED，新 23:59 行 PENDING —— anchor 永不重锚，unique(plan_id, planned_at) 无碰撞
        Long cancelledRows = doseRecordMapper.selectCount(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planId)
                .eq(DoseRecordPO::getStatus, "CANCELLED"));
        assertEquals(14, cancelledRows);

        List<DoseRecordPO> rows = doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planId));
        assertEquals(28, rows.size(), "旧 14 条取消 + 新 14 条待服");
        Long cancelEvents = doseEventMapper.selectCount(new LambdaQueryWrapper<DoseEventPO>()
                .in(DoseEventPO::getDoseId, rows.stream().map(DoseRecordPO::getId).toList())
                .eq(DoseEventPO::getToStatus, "CANCELLED"));
        assertEquals(14, cancelEvents);
    }

    @Test
    void sameTimeUpdateReopensCancelledRows() throws Exception {
        long planId = createPlan("23:59");   // v1：每天 23:59

        // 变更为同样 23:59（只改 missPolicy/文案）：旧行 CANCELLED 后新版本插入撞唯一键 → 重开
        String spec = """
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"23:59"}],
                 "course":{"days":30},
                 "missPolicy":"SKIP","doseText":"半片"}""";
        String body = "{\"spec\":" + quoted(spec) + "}";

        mockMvc.perform(put("/api/plans/{id}", planId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.cancelledDoses").value(14))
                .andExpect(jsonPath("$.data.expandedDoses").value(14));

        // 行数仍 14（重开而非新插），全部回到 PENDING 且挂到 v2
        List<DoseRecordPO> rows = doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planId));
        assertEquals(14, rows.size());
        assertEquals(14, pendingCount(planId));
        rows.forEach(row -> {
            assertEquals(2, row.getPlanVersion());
            assertEquals("PENDING", row.getStatus());
            assertEquals("SKIP", row.getMissPolicy());
            assertEquals("半片", row.getDoseText());
        });

        // 重开留事件：CANCELLED→PENDING 14 条
        Long reopenEvents = doseEventMapper.selectCount(new LambdaQueryWrapper<DoseEventPO>()
                .in(DoseEventPO::getDoseId, rows.stream().map(DoseRecordPO::getId).toList())
                .eq(DoseEventPO::getFromStatus, "CANCELLED")
                .eq(DoseEventPO::getToStatus, "PENDING"));
        assertEquals(14, reopenEvents);
    }

    @Test
    void stoppedPlanCannotBeUpdated() throws Exception {
        long planId = createPlan("23:58");
        mockMvc.perform(post("/api/plans/{id}/stop", planId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"停药\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/plans/{id}", planId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(dailySpec("10:00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void invalidNewSpecLeavesPlanUntouched() throws Exception {
        long planId = createPlan("23:58");

        String badSpec = "{\"freq\":{\"type\":\"WEEKLY\",\"days\":[9]},\"times\":[{\"slot\":\"fixed\",\"time\":\"08:00\"}],\"missPolicy\":\"SKIP\",\"doseText\":\"x\"}";
        mockMvc.perform(put("/api/plans/{id}", planId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"spec\":" + "\"" + badSpec.replace("\"", "\\\"") + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2101));

        assertEquals(1, dosePlanMapper.selectById(planId).getVersion());
        assertEquals(14, pendingCount(planId));
    }
}
