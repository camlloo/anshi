package dev.anshi.family;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 长辈档案 API：建档自动 OWNER、我监护的列表、饭点编辑、邀请监护人、越权 403。 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
@AutoConfigureMockMvc
@Transactional
class ElderApiTests {

    @Autowired MockMvc mockMvc;
    @Autowired JwtService jwtService;
    @Autowired UserMapper userMapper;
    @Autowired ElderMapper elderMapper;
    @Autowired FamilyMemberMapper familyMemberMapper;
    @Autowired PasswordEncoder passwordEncoder;

    private String token;

    @BeforeEach
    void seedUser() {
        // 测试主账号（唯一用户名避免冲突）
        String username = "m3elder_" + System.nanoTime();
        UserPO user = new UserPO();
        user.setUsername(username);
        user.setPhone("13800000" + (System.nanoTime() % 100));
        user.setPasswordHash(passwordEncoder.encode("pass1234"));
        user.setCreatedAt(LocalDateTime.now());
        userMapper.insert(user);
        token = jwtService.issueUserToken(user.getId());
    }

    @Test
    void createAutoGrantsOwnerAndListMine() throws Exception {
        String body = """
                {"name":"测试奶奶","birthday":"1948-03-01",
                 "mealClock":{"breakfast":"07:00","lunch":"12:00","dinner":"18:00"},
                 "bedtime":"21:30"}""";
        String resp = mockMvc.perform(post("/api/elders").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        long elderId = readLong(resp, "$.data.elderId");

        mockMvc.perform(get("/api/elders").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("测试奶奶"))
                .andExpect(jsonPath("$.data[0].role").value("OWNER"))
                .andExpect(jsonPath("$.data[0].mealClock.breakfast").value("07:00"));

        // 详情（成员可见）
        mockMvc.perform(get("/api/elders/{id}", elderId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bedtime").value("21:30:00"));
    }

    @Test
    void updateMealClockOnlyAffectsUnexpandedDoses() throws Exception {
        String resp = mockMvc.perform(post("/api/elders").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"爷爷\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        long elderId = readLong(resp, "$.data.elderId");

        // DB 层饭点默认值（缺省 07:30/12:00/18:30）
        ElderPO elder = elderMapper.selectById(elderId);
        org.junit.jupiter.api.Assertions.assertTrue(elder.getMealClock().contains("07:30"));

        mockMvc.perform(put("/api/elders/{id}", elderId).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mealClock\":{\"breakfast\":\"08:15\"}}"))
                .andExpect(status().isOk());

        elder = elderMapper.selectById(elderId);
        org.junit.jupiter.api.Assertions.assertTrue(elder.getMealClock().contains("08:15"));
        org.junit.jupiter.api.Assertions.assertTrue(elder.getMealClock().contains("12:00"),
                "未提供的餐点保留默认值");
    }

    @Test
    void inviteGuardianByPhone() throws Exception {
        String resp = mockMvc.perform(post("/api/elders").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"奶奶\"}"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        long elderId = readLong(resp, "$.data.elderId");

        // 被邀请人：手机号已注册
        UserPO invitee = new UserPO();
        invitee.setUsername("m3invitee_" + System.nanoTime());
        invitee.setPhone("13900001111");
        invitee.setPasswordHash(passwordEncoder.encode("pass1234"));
        invitee.setCreatedAt(LocalDateTime.now());
        userMapper.insert(invitee);

        mockMvc.perform(post("/api/elders/{id}/members", elderId).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"13900001111\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(invitee.getId()));

        // 未注册手机号 → 404
        mockMvc.perform(post("/api/elders/{id}/members", elderId).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"19999999999\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void nonMemberCannotAccessElder() throws Exception {
        String resp = mockMvc.perform(post("/api/elders").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"奶奶\"}"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        long elderId = readLong(resp, "$.data.elderId");

        // 另一个用户
        UserPO stranger = new UserPO();
        stranger.setUsername("m3stranger_" + System.nanoTime());
        stranger.setPasswordHash(passwordEncoder.encode("pass1234"));
        stranger.setCreatedAt(LocalDateTime.now());
        userMapper.insert(stranger);
        String strangerToken = jwtService.issueUserToken(stranger.getId());

        mockMvc.perform(get("/api/elders/{id}", elderId).header("Authorization", "Bearer " + strangerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1003));

        mockMvc.perform(put("/api/elders/{id}", elderId).header("Authorization", "Bearer " + strangerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"改名\"}"))
                .andExpect(status().isForbidden());
    }

    private static long readLong(String json, String path) {
        return ((Number) com.jayway.jsonpath.JsonPath.read(json, path)).longValue();
    }

    @Test
    void onlyOwnerCanInviteAndRemoveMembers() throws Exception {
        String resp = mockMvc.perform(post("/api/elders").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"奶奶\"}"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        long elderId = readLong(resp, "$.data.elderId");

        // OWNER 邀请 GUARDIAN
        UserPO invitee = new UserPO();
        invitee.setUsername("m3guard_" + System.nanoTime());
        invitee.setPhone("13700002222");
        invitee.setPasswordHash(passwordEncoder.encode("pass1234"));
        invitee.setCreatedAt(LocalDateTime.now());
        userMapper.insert(invitee);
        String guardianToken = jwtService.issueUserToken(invitee.getId());

        mockMvc.perform(post("/api/elders/{id}/members", elderId).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"13700002222\"}"))
                .andExpect(status().isOk());

        // GUARDIAN 尝试邀请 → 403（M4 权限收口：管理操作仅 OWNER）
        UserPO third = new UserPO();
        third.setUsername("m3third_" + System.nanoTime());
        third.setPhone("13700003333");
        third.setPasswordHash(passwordEncoder.encode("pass1234"));
        third.setCreatedAt(LocalDateTime.now());
        userMapper.insert(third);

        mockMvc.perform(post("/api/elders/{id}/members", elderId).header("Authorization", "Bearer " + guardianToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"13700003333\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1003));

        // GUARDIAN 尝试移除成员 → 403
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/elders/{id}/members/{userId}", elderId, invitee.getId())
                        .header("Authorization", "Bearer " + guardianToken))
                .andExpect(status().isForbidden());

        // OWNER 移除 GUARDIAN → 200；重复移除 → 404；移除 OWNER 自己 → 400
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/elders/{id}/members/{userId}", elderId, invitee.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/elders/{id}/members/{userId}", elderId, invitee.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/elders/{id}/members/{userId}", elderId,
                                jwtService.parse(token).userId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }

    @Test
    void elderTokenCannotManageProfile() throws Exception {
        String resp = mockMvc.perform(post("/api/elders").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"奶奶\"}"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        long elderId = readLong(resp, "$.data.elderId");
        String elderToken = jwtService.issueElderToken(elderId);

        mockMvc.perform(post("/api/elders/{id}/members", elderId).header("Authorization", "Bearer " + elderToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"13900001111\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1003));
    }
}
