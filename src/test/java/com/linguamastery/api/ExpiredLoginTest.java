package com.linguamastery.api;

import com.jayway.jsonpath.JsonPath;
import com.linguamastery.api.model.User;
import com.linguamastery.api.security.JwtTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExpiredLoginTest extends IntegrationTest {

    @Autowired
    private JwtTokenProvider tokenProvider;
    @Value("${jwt.secret}")
    private String secret;

    @Test
    @DisplayName("登入有效時可用，過期、未登入或帳號已不存在回 401")
    void expiredLoginReturns401() throws Exception {
        User owner = createUser(true);
        String expired = new JwtTokenProvider(secret, -1000).generateToken(owner.getEmail(), owner.getPassword());

        mvc.perform(get("/api/books").header("Authorization", "Bearer " + tokenProvider.generateToken(owner.getEmail(), owner.getPassword())))
                .andExpect(status().isOk());
        mvc.perform(get("/api/books").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/books"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/books").header("Authorization", "Bearer " + tokenProvider.generateToken("gone@example.test", "unused")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("登入維持 30 天")
    void loginLastsThirtyDays() {
        String payload = tokenProvider.generateToken("someone@example.test", "unused").split("\\.")[1];
        String json = new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8);
        long issuedAt = ((Number) JsonPath.read(json, "$.iat")).longValue();
        long expiresAt = ((Number) JsonPath.read(json, "$.exp")).longValue();

        assertThat(Duration.ofSeconds(expiresAt - issuedAt)).isBetween(Duration.ofDays(30).minusSeconds(2), Duration.ofDays(30).plusSeconds(2));
    }
}
