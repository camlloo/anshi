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

/** intake 三道闸——修复回路耗尽（mock-mode=parse-error）→ 2302"请手动录入"降级态。 */
@SpringBootTest(properties = {
        "anshi.llm.mock-mode=parse-error",
        "anshi.scheduler.enabled=false"})
@AutoConfigureMockMvc
@Transactional
class IntakeParseErrorTests {

    @Autowired MockMvc mockMvc;
    @Autowired dev.anshi.security.JwtService jwtService;

    @Test
    void repairLoopExhaustedReturns2302() throws Exception {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.set("Authorization", "Bearer " + jwtService.issueUserToken(99L));
        mockMvc.perform(multipart("/api/intake/draft")
                        .file(new MockMultipartFile("image", "box.jpg", "image/jpeg",
                                "fake".getBytes(StandardCharsets.UTF_8)))
                        .headers(headers))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2302))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("请手动录入")));
    }
}
