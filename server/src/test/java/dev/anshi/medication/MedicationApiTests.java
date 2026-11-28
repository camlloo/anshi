package dev.anshi.medication;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.mapper.FamilyMemberMapper;
import dev.anshi.persistence.mapper.MedicationMapper;
import dev.anshi.persistence.mapper.NotificationMapper;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.persistence.po.FamilyMemberPO;
import dev.anshi.persistence.po.NotificationPO;
import dev.anshi.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 建档链 API：手动建档、配伍禁忌 2103 黄卡 + confirmWarnings 二次提交 + 留痕、
 * 拍照草稿 → 确认（草稿一次性）。
 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
@AutoConfigureMockMvc
@Transactional
class MedicationApiTests {

    @Autowired MockMvc mockMvc;
    @Autowired JwtService jwtService;
    @Autowired ElderMapper elderMapper;
    @Autowired FamilyMemberMapper familyMemberMapper;
    @Autowired MedicationMapper medicationMapper;
    @Autowired NotificationMapper notificationMapper;

    private Long elderId;
    private String token;

    @BeforeEach
    void seed() {
        ElderPO elder = new ElderPO();
        elder.setOwnerUserId(1L);
        elder.setName("建档奶奶");
        elder.setMealClock("{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:30\"}");
        elder.setBedtime(java.time.LocalTime.of(22, 0));
        elder.setCreatedAt(LocalDateTime.now());
        elderMapper.insert(elder);
        elderId = elder.getId();

        FamilyMemberPO member = new FamilyMemberPO();
        member.setElderId(elderId);
        member.setUserId(1L);
        member.setRole("OWNER");
        familyMemberMapper.insert(member);

        token = jwtService.issueUserToken(1L);
    }

    @Test
    void manualCreateAndList() throws Exception {
        mockMvc.perform(post("/api/elders/{id}/medications", elderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"缬沙坦胶囊\",\"spec\":\"80mg×7粒\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.medicationId").exists())
                .andExpect(jsonPath("$.data.confirmedWarnings.length()").value(0));

        mockMvc.perform(get("/api/medications").param("elderId", String.valueOf(elderId))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data[0].source").value("MANUAL"));
    }

    @Test
    void drugRuleHitReturns2103AndRequiresConfirm() throws Exception {
        // 先建缬沙坦（规则：氯化钾 × 缬沙坦 DANGER）
        mockMvc.perform(post("/api/elders/{id}/medications", elderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"缬沙坦胶囊\"}"))
                .andExpect(status().isOk());

        // 再建氯化钾 → 2103 黄卡（DANGER）
        mockMvc.perform(post("/api/elders/{id}/medications", elderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"氯化钾缓释片\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2103))
                .andExpect(jsonPath("$.data.warnings[0].severity").value("DANGER"))
                .andExpect(jsonPath("$.data.warnings[0].rule").value("氯化钾 × 缬沙坦"));

        // 二次提交 confirmWarnings=true → 成功 + 留痕
        mockMvc.perform(post("/api/elders/{id}/medications", elderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"氯化钾缓释片\",\"confirmWarnings\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.confirmedWarnings[0].severity").value("DANGER"));

        Long audits = notificationMapper.selectCount(new LambdaQueryWrapper<NotificationPO>()
                .eq(NotificationPO::getTemplateCode, "DRUG_RULE_CONFIRMED")
                .eq(NotificationPO::getBizType, "DRUG_RULE"));
        org.junit.jupiter.api.Assertions.assertEquals(1, audits, "确认警示须留审计");
    }

    @Test
    void photoDraftConfirmFlowAndOneShotDraft() throws Exception {
        // 闸3 前置：拍照 → MockProvider 返回 demo 草稿（苯磺酸氨氯地平片）
        String draftResp = mockMvc.perform(multipart("/api/intake/draft")
                        .file(new MockMultipartFile("image", "box.jpg", "image/jpeg",
                                "fakeimage".getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draft.name").value("苯磺酸氨氯地平片"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String draftId = com.jayway.jsonpath.JsonPath.read(draftResp, "$.data.draftId");

        // 确认草稿（人做决定：显式修订规格）→ 药品 source=SCAN
        mockMvc.perform(post("/api/elders/{id}/medications", elderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"draftId\":\"" + draftId + "\",\"spec\":\"修订后的规格\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.medicationId").exists());

        mockMvc.perform(get("/api/medications").param("elderId", String.valueOf(elderId))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("苯磺酸氨氯地平片"))
                .andExpect(jsonPath("$.data[0].spec").value("修订后的规格"))
                .andExpect(jsonPath("$.data[0].source").value("SCAN"));

        // 草稿一次性：同一 draftId 二次确认 → 404
        mockMvc.perform(post("/api/elders/{id}/medications", elderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"draftId\":\"" + draftId + "\"}"))
                .andExpect(status().isNotFound());
    }
}
