package dev.anshi.family;

import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.mapper.FamilyMemberMapper;
import dev.anshi.persistence.mapper.UserMapper;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.persistence.po.FamilyMemberPO;
import dev.anshi.persistence.po.UserPO;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 长辈平板配对：生成/查看/兑换短令牌（一次性）。 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
@AutoConfigureMockMvc
@Transactional
class PairCodeApiTests {

    @Autowired MockMvc mockMvc;
    @Autowired JwtService jwtService;
    @Autowired UserMapper userMapper;
    @Autowired ElderMapper elderMapper;
    @Autowired FamilyMemberMapper familyMemberMapper;

    private Long elderId;
    private String token;

    @BeforeEach
    void seed() {
        UserPO user = new UserPO();
        user.setUsername("m5pair_" + System.nanoTime());
        user.setPasswordHash("$2a$10$dummy");
        user.setCreatedAt(LocalDateTime.now());
        userMapper.insert(user);

        ElderPO elder = new ElderPO();
        elder.setOwnerUserId(user.getId());
        elder.setName("配对奶奶");
        elder.setMealClock("{}");
        elder.setCreatedAt(LocalDateTime.now());
        elderMapper.insert(elder);
        elderId = elder.getId();

        FamilyMemberPO member = new FamilyMemberPO();
        member.setElderId(elderId);
        member.setUserId(user.getId());
        member.setRole("OWNER");
        familyMemberMapper.insert(member);

        token = jwtService.issueUserToken(user.getId());
    }

    @Test
    void generateExchangeAndOneShot() throws Exception {
        // 生成配对码
        String resp = mockMvc.perform(post("/api/elders/{id}/pair-code", elderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value(org.hamcrest.Matchers.matchesRegex("\\d{6}")))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String code = com.jayway.jsonpath.JsonPath.read(resp, "$.data.code");

        // 兑换 → 长辈短令牌（绑定该 elder）
        String loginResp = mockMvc.perform(post("/api/auth/elder-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String elderToken = com.jayway.jsonpath.JsonPath.read(loginResp, "$.data.token");
        JwtService.AuthPrincipal principal = jwtService.parse(elderToken);
        assertEquals(JwtService.TokenType.ELDER, principal.type());
        assertEquals(elderId, principal.elderId());

        // 一次性：第二次兑换 → 400
        mockMvc.perform(post("/api/auth/elder-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isBadRequest());

        // 错误码格式 → 400
        mockMvc.perform(post("/api/auth/elder-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"12ab45\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rotateInvalidatesOldCode() throws Exception {
        String r1 = mockMvc.perform(post("/api/elders/{id}/pair-code", elderId)
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String code1 = com.jayway.jsonpath.JsonPath.read(r1, "$.data.code");

        String r2 = mockMvc.perform(post("/api/elders/{id}/pair-code", elderId)
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String code2 = com.jayway.jsonpath.JsonPath.read(r2, "$.data.code");

        assertNotEquals(code1, code2);

        // 旧码作废
        mockMvc.perform(post("/api/auth/elder-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code1 + "\"}"))
                .andExpect(status().isBadRequest());
        // 新码可兑换
        mockMvc.perform(post("/api/auth/elder-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code2 + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void currentReturnsSameCodeWithinTtl() throws Exception {
        String r1 = mockMvc.perform(get("/api/elders/{id}/pair-code", elderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String code1 = com.jayway.jsonpath.JsonPath.read(r1, "$.data.code");

        String r2 = mockMvc.perform(get("/api/elders/{id}/pair-code", elderId)
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String code2 = com.jayway.jsonpath.JsonPath.read(r2, "$.data.code");

        assertEquals(code1, code2, "TTL 内重复查看返回同一码");
    }

    @Test
    void nonMemberCannotReadPairCode() throws Exception {
        String stranger = jwtService.issueUserToken(999L);
        mockMvc.perform(get("/api/elders/{id}/pair-code", elderId)
                        .header("Authorization", "Bearer " + stranger))
                .andExpect(status().isForbidden());
    }
}
