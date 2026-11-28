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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 方案生效链（建档链最后一环）：2101 字段级校验 / 2102 空展开拒绝 / 创建即物化 14 天 / 停药留事件。
 * 时点用 23:59 保证"未来 PENDING"与运行时刻无关。
 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
@AutoConfigureMockMvc
@Transactional
class PlanApiTests {

    @Autowired MockMvc mockMvc;
    @Autowired JwtService jwtService;
    @Autowired ElderMapper elderMapper;
    @Autowired FamilyMemberMapper familyMemberMapper;
    @Autowired MedicationMapper medicationMapper;
    @Autowired DosePlanMapper dosePlanMapper;
    @Autowired DoseRecordMapper doseRecordMapper;
    @Autowired DoseEventMapper doseEventMapper;

    private Long elderId;
    private Long medicationId;
    private String token;

    @BeforeEach
    void seed() {
        ElderPO elder = new ElderPO();
        elder.setOwnerUserId(1L);
        elder.setName("方案奶奶");
        elder.setMealClock("{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:30\"}");
        elder.setBedtime(LocalTime.of(22, 0));
        elder.setCreatedAt(LocalDateTime.now());
        elderMapper.insert(elder);
        elderId = elder.getId();

        FamilyMemberPO member = new FamilyMemberPO();
        member.setElderId(elderId);
        member.setUserId(1L);
        member.setRole("OWNER");
        familyMemberMapper.insert(member);

        MedicationPO med = new MedicationPO();
        med.setElderId(elderId);
        med.setName("氨氯地平片");
        med.setSource("MANUAL");
        med.setStatus("ACTIVE");
        med.setCreatedAt(LocalDateTime.now());
        medicationMapper.insert(med);
        medicationId = med.getId();

        token = jwtService.issueUserToken(1L);
    }

    private static String dailySpec() {
        return """
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"23:59"}],
                 "course":{"days":30},
                 "missPolicy":"TAKE_ASAP","doseText":"1 片（5mg）"}""";
    }

    @Test
    void createPlanHappyPath() throws Exception {
        String body = "{\"spec\":" + quoted(dailySpec()) + "}";
        String resp = mockMvc.perform(post("/api/medications/{id}/plans", medicationId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.expandedDoses").value(14))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        long planId = readLong(resp, "$.data.planId");

        DosePlanPO plan = dosePlanMapper.selectById(planId);
        org.junit.jupiter.api.Assertions.assertEquals("ACTIVE", plan.getStatus());
        org.junit.jupiter.api.Assertions.assertEquals(LocalDate.now().plusDays(29), plan.getEndDate());

        Long rows = doseRecordMapper.selectCount(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planId));
        org.junit.jupiter.api.Assertions.assertEquals(14, rows);
    }

    @Test
    void invalidSpecReturns2101WithFieldErrors() throws Exception {
        String badSpec = "{\"freq\":{\"type\":\"WEEKLY\",\"days\":[9]},\"times\":[{\"slot\":\"fixed\",\"time\":\"08:00\"}],\"missPolicy\":\"SKIP\",\"doseText\":\"x\"}";
        mockMvc.perform(post("/api/medications/{id}/plans", medicationId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"spec\":" + quoted(badSpec) + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2101))
                .andExpect(jsonPath("$.data.errors[0].field").value("freq.days"));
    }

    @Test
    void dryRunEmptyReturns2102() throws Exception {
        // SINGLE 日期落在 1 天疗程之外：静态校验合法，dry-run 兜住
        String spec = "{\"freq\":{\"type\":\"SINGLE\",\"dates\":[\"%s\"]},\"times\":[{\"slot\":\"fixed\",\"time\":\"08:00\"}],\"course\":{\"days\":1},\"missPolicy\":\"SKIP\",\"doseText\":\"术前\"}"
                .formatted(LocalDate.now().plusDays(10));
        mockMvc.perform(post("/api/medications/{id}/plans", medicationId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"spec\":" + quoted(spec) + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2102));
    }

    @Test
    void stopCancelsFutureDosesAndLeavesAudit() throws Exception {
        String body = "{\"spec\":" + quoted(dailySpec()) + "}";
        String resp = mockMvc.perform(post("/api/medications/{id}/plans", medicationId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        long planId = readLong(resp, "$.data.planId");

        mockMvc.perform(post("/api/plans/{id}/stop", planId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"医生调整用药\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cancelledDoses").value(14));

        org.junit.jupiter.api.Assertions.assertEquals("CANCELLED",
                dosePlanMapper.selectById(planId).getStatus());
        org.junit.jupiter.api.Assertions.assertEquals("STOPPED",
                medicationMapper.selectById(medicationId).getStatus());

        Long cancelEvents = doseEventMapper.selectCount(new LambdaQueryWrapper<DoseEventPO>()
                .eq(DoseEventPO::getToStatus, "CANCELLED")
                .eq(DoseEventPO::getActor, "SYSTEM"));
        org.junit.jupiter.api.Assertions.assertEquals(14, cancelEvents, "每次取消留审计事件");

        // 二次停药 → 400
        mockMvc.perform(post("/api/plans/{id}/stop", planId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"again\"}"))
                .andExpect(status().isBadRequest());
    }

    /** JSON 字符串字面量转义后嵌入外层 JSON body。 */
    private static String quoted(String json) {
        return "\"" + json.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "") + "\"";
    }

    private static long readLong(String json, String path) {
        return ((Number) com.jayway.jsonpath.JsonPath.read(json, path)).longValue();
    }
}
