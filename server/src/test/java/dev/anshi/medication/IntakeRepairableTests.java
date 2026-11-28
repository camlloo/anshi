package dev.anshi.medication;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * intake 三道闸——修复回路成功案例（mock-mode=repairable）：
 * 首轮 schema 不过 → 错误回喂 Provider → 第 2 轮合法 → 草稿落 Redis。
 */
@SpringBootTest(properties = {
        "anshi.llm.mock-mode=repairable",
        "anshi.scheduler.enabled=false"})
@AutoConfigureMockMvc
@Transactional
class IntakeRepairableTests {

    @Autowired MockMvc mockMvc;
    @Autowired dev.anshi.security.JwtService jwtService;

    private org.springframework.http.HttpHeaders auth() {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.set("Authorization", "Bearer " + jwtService.issueUserToken(99L));
        return headers;
    }

    @Test
    void repairLoopSucceedsOnSecondAttempt() throws Exception {
        mockMvc.perform(multipart("/api/intake/draft")
                        .file(new MockMultipartFile("image", "box.jpg", "image/jpeg",
                                "fake".getBytes(StandardCharsets.UTF_8)))
                        .headers(auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftId").exists())
                .andExpect(jsonPath("$.data.draft.name").value("苯磺酸氨氯地平片"))
                .andExpect(jsonPath("$.data.draft.doseText").value("1 片（5mg）"));
    }

    @Test
    void emptyImageRejected() throws Exception {
        mockMvc.perform(multipart("/api/intake/draft")
                        .file(new MockMultipartFile("image", "box.jpg", "image/jpeg", new byte[0]))
                        .headers(auth()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(1001));
    }
}
