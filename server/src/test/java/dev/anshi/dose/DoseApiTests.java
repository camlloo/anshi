package dev.anshi.dose;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.mapper.FamilyMemberMapper;
import dev.anshi.persistence.mapper.NotificationMapper;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.persistence.po.FamilyMemberPO;
import dev.anshi.persistence.po.NotificationPO;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** dose API：CAS 幂等 take/skip、今日卡、历史分页、2202 长辈令牌越权。 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
@AutoConfigureMockMvc
@Transactional
class DoseApiTests {

    @Autowired MockMvc mockMvc;
    @Autowired JwtService jwtService;
    @Autowired DoseRecordMapper doseRecordMapper;
    @Autowired FamilyMemberMapper familyMemberMapper;
    @Autowired NotificationMapper notificationMapper;

    private Long elderId;
    private Long otherElderId;
    private Long doseId;
    private String guardianToken;
    private String elderToken;

    @BeforeEach
    void seed() {
        elderId = 901L;      // 直接造行：elder 表在本测试不建档（档案 API 属 M3）
        otherElderId = 902L;
        LocalDateTime planned = LocalDateTime.now().withHour(8).withMinute(0).withSecond(0).withNano(0);

        DoseRecordPO dose = new DoseRecordPO();
        dose.setPlanId(1L);
        dose.setPlanVersion(1);
        dose.setElderId(elderId);
        dose.setPlannedAt(planned);
        dose.setDoseText("1 片");
        dose.setMissPolicy("TAKE_ASAP");
        dose.setStatus("PENDING");
        dose.setEscalationStage(0);
        doseRecordMapper.insert(dose);
        doseId = dose.getId();

        for (long uid : new long[]{1L, 2L}) {
            FamilyMemberPO member = new FamilyMemberPO();
            member.setElderId(elderId);
            member.setUserId(uid);
            member.setRole(uid == 1 ? "OWNER" : "GUARDIAN");
            familyMemberMapper.insert(member);
        }

        guardianToken = jwtService.issueUserToken(1L);
        elderToken = jwtService.issueElderToken(elderId);
    }

    @Test
    void todayCardShowsPendingDose() throws Exception {
        mockMvc.perform(get("/api/doses/today").param("elderId", elderId.toString())
                        .header("Authorization", "Bearer " + guardianToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data[0].missPolicyText").value("240 分钟内可补服"))
                .andExpect(jsonPath("$.data[0].canTake").value(true));
    }

    @Test
    void takeIsCasIdempotent() throws Exception {
        // 首次：idempotent=false
        mockMvc.perform(post("/api/doses/{id}/take", doseId)
                        .header("Authorization", "Bearer " + guardianToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("TAKEN"))
                .andExpect(jsonPath("$.data.idempotent").value(false));

        // 重复点击：同一终态 + idempotent=true
        mockMvc.perform(post("/api/doses/{id}/take", doseId)
                        .header("Authorization", "Bearer " + guardianToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("TAKEN"))
                .andExpect(jsonPath("$.data.idempotent").value(true));
    }

    @Test
    void takeOnMissedDoseRejectedByStateMachine() throws Exception {
        DoseRecordPO row = doseRecordMapper.selectById(doseId);
        row.setStatus("MISSED");
        doseRecordMapper.updateById(row);

        mockMvc.perform(post("/api/doses/{id}/take", doseId)
                        .header("Authorization", "Bearer " + guardianToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2201));
    }

    @Test
    void skipNotifiesGuardians() throws Exception {
        mockMvc.perform(post("/api/doses/{id}/skip", doseId)
                        .header("Authorization", "Bearer " + guardianToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"NO_APPETITE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SKIPPED"));

        List<NotificationPO> rows = notificationMapper.selectList(
                new LambdaQueryWrapper<NotificationPO>().eq(NotificationPO::getTemplateCode, "DOSE_SKIPPED"));
        org.junit.jupiter.api.Assertions.assertEquals(2, rows.size(), "两位家庭成员各一条");

        // 已 SKIPPED 再 take → 2201
        mockMvc.perform(post("/api/doses/{id}/take", doseId)
                        .header("Authorization", "Bearer " + guardianToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2201));
    }

    @Test
    void elderTokenCannotTouchOtherProfile() throws Exception {
        // 别的档案的 dose
        DoseRecordPO other = new DoseRecordPO();
        other.setPlanId(2L);
        other.setPlanVersion(1);
        other.setElderId(otherElderId);
        other.setPlannedAt(LocalDateTime.now().withHour(9).withMinute(0).withSecond(0).withNano(0));
        other.setDoseText("2 片");
        other.setMissPolicy("SKIP");
        other.setStatus("PENDING");
        other.setEscalationStage(0);
        doseRecordMapper.insert(other);

        // 长辈令牌(elderId=901) 操作 902 的 dose → 2202
        mockMvc.perform(post("/api/doses/{id}/take", other.getId())
                        .header("Authorization", "Bearer " + elderToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2202));

        // 今日卡越权查看 → 2202
        mockMvc.perform(get("/api/doses/today").param("elderId", otherElderId.toString())
                        .header("Authorization", "Bearer " + elderToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(2202));

        // 自己的可以看
        mockMvc.perform(get("/api/doses/today").param("elderId", elderId.toString())
                        .header("Authorization", "Bearer " + elderToken))
                .andExpect(status().isOk());
    }

    @Test
    void historyPagedWithAuditEvents() throws Exception {
        mockMvc.perform(post("/api/doses/{id}/take", doseId)
                        .header("Authorization", "Bearer " + guardianToken))
                .andExpect(status().isOk());

        String today = java.time.LocalDate.now().toString();
        mockMvc.perform(get("/api/doses")
                        .param("elderId", elderId.toString())
                        .param("from", today)
                        .param("to", today)
                        .header("Authorization", "Bearer " + guardianToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].status").value("TAKEN"))
                .andExpect(jsonPath("$.data.records[0].events[0].toStatus").value("TAKEN"))
                .andExpect(jsonPath("$.data.records[0].events[0].actor").value("GUARDIAN"));
    }

    @Test
    void notificationsListRequiresAuthAndFiltersByElder() throws Exception {
        mockMvc.perform(get("/api/notifications").param("elderId", elderId.toString()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/notifications").param("elderId", elderId.toString())
                        .header("Authorization", "Bearer " + guardianToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }
}
