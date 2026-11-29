package dev.anshi.report;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.mapper.FamilyMemberMapper;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.persistence.po.FamilyMemberPO;
import dev.anshi.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 周报指标（M4 验收：手算样例核验）：
 * 本周 4 服 1 跳 1 漏 → adherence = 4/6 = 0.6667；上周 1 服 1 漏 → 0.5；环比 +0.1667；
 * MISSED 在周三晚餐 → 矩阵 [2][2] == 1。
 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
@AutoConfigureMockMvc
@Transactional
class ReportApiTests {

    @Autowired MockMvc mockMvc;
    @Autowired JwtService jwtService;
    @Autowired ElderMapper elderMapper;
    @Autowired FamilyMemberMapper familyMemberMapper;
    @Autowired DoseRecordMapper doseRecordMapper;

    private Long elderId;
    private Long emptyElderId;
    private String token;
    private LocalDate monday;

    @BeforeEach
    void seed() {
        monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        ElderPO elder = new ElderPO();
        elder.setOwnerUserId(1L);
        elder.setName("周报奶奶");
        elder.setMealClock("{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:30\"}");
        elder.setBedtime(LocalTime.of(22, 0));
        elder.setCreatedAt(LocalDateTime.now());
        elderMapper.insert(elder);
        elderId = elder.getId();

        ElderPO emptyElder = new ElderPO();
        emptyElder.setOwnerUserId(1L);
        emptyElder.setName("无记录爷爷");
        emptyElder.setMealClock("{}");
        emptyElder.setBedtime(LocalTime.of(22, 0));
        emptyElder.setCreatedAt(LocalDateTime.now());
        elderMapper.insert(emptyElder);
        emptyElderId = emptyElder.getId();

        for (Long eid : new Long[]{elderId, emptyElderId}) {
            FamilyMemberPO member = new FamilyMemberPO();
            member.setElderId(eid);
            member.setUserId(1L);
            member.setRole("OWNER");
            familyMemberMapper.insert(member);
        }
        token = jwtService.issueUserToken(1L);

        // 本周：4 TAKEN（不同天不同时段）+ 1 SKIPPED + 1 MISSED（周三晚餐 → day=2, slot=2）
        dose(elderId, monday.atTime(8, 0), "TAKEN");
        dose(elderId, monday.plusDays(1).atTime(12, 30), "TAKEN");
        dose(elderId, monday.plusDays(2).atTime(8, 10), "TAKEN");
        dose(elderId, monday.plusDays(4).atTime(21, 0), "TAKEN");
        dose(elderId, monday.plusDays(3).atTime(8, 0), "SKIPPED");
        dose(elderId, monday.plusDays(2).atTime(18, 30), "MISSED");

        // 上周：1 TAKEN + 1 MISSED → 0.5
        dose(elderId, monday.minusDays(7).atTime(8, 0), "TAKEN");
        dose(elderId, monday.minusDays(5).atTime(12, 0), "MISSED");
    }

    private void dose(Long eid, LocalDateTime plannedAt, String status) {
        DoseRecordPO row = new DoseRecordPO();
        row.setPlanId(1L);
        row.setPlanVersion(1);
        row.setElderId(eid);
        row.setPlannedAt(plannedAt);
        row.setDoseText("1 片");
        row.setMissPolicy("TAKE_ASAP");
        row.setStatus(status);
        row.setEscalationStage(0);
        doseRecordMapper.insert(row);
    }

    @Test
    void weeklyMetricsMatchHandComputation() throws Exception {
        mockMvc.perform(get("/api/reports/weekly").param("elderId", String.valueOf(elderId))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adherence").value(4.0 / 6.0))
                .andExpect(jsonPath("$.data.trendVsLastWeek.thisWeek").value(4.0 / 6.0))
                .andExpect(jsonPath("$.data.trendVsLastWeek.lastWeek").value(0.5))
                .andExpect(jsonPath("$.data.trendVsLastWeek.delta").value(4.0 / 6.0 - 0.5))
                .andExpect(jsonPath("$.data.missedBySlot[2][2]").value(1))   // 周三 × 晚餐
                .andExpect(jsonPath("$.data.missedBySlot[6][3]").value(0))
                .andExpect(jsonPath("$.data.insights.length()").value(org.hamcrest.Matchers.greaterThan(0)));
    }

    @Test
    void emptyWeekReturnsNullAdherenceWithInsight() throws Exception {
        mockMvc.perform(get("/api/reports/weekly").param("elderId", String.valueOf(emptyElderId))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adherence").doesNotExist())
                .andExpect(jsonPath("$.data.insights[0]").value("本周暂无服药记录"));
    }

    @Test
    void lastWeekReportQueriesPreviousWindow() throws Exception {
        // 指定上周任意一天：本周数据不进来，上周的 1 服 1 漏 → adherence 0.5；
        // 上上周无数据 → lastWeek/delta 为空
        mockMvc.perform(get("/api/reports/weekly")
                        .param("elderId", String.valueOf(elderId))
                        .param("week", monday.minusDays(2).toString())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adherence").value(0.5))
                .andExpect(jsonPath("$.data.trendVsLastWeek.lastWeek").doesNotExist())
                .andExpect(jsonPath("$.data.trendVsLastWeek.delta").doesNotExist());
    }

    @Test
    void nonMemberForbidden() throws Exception {
        String strangerToken = jwtService.issueUserToken(777L);
        mockMvc.perform(get("/api/reports/weekly").param("elderId", String.valueOf(elderId))
                        .header("Authorization", "Bearer " + strangerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1003));
    }

    @Test
    void elderTokenCrossProfileRejected() throws Exception {
        String elderToken = jwtService.issueElderToken(emptyElderId);
        mockMvc.perform(get("/api/reports/weekly").param("elderId", String.valueOf(elderId))
                        .header("Authorization", "Bearer " + elderToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2202));
    }
}
