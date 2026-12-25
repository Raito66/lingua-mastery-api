package com.linguamastery.api;

import com.linguamastery.api.model.User;
import com.linguamastery.api.security.JwtTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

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
}
