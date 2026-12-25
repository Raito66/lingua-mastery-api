package com.linguamastery.api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MailFailureTest extends IntegrationTest {

    private static final String UNKNOWN_EMAIL = "nobody@example.test";

    @BeforeEach
    void mailServiceIsDown() {
        doThrow(new RuntimeException("mail down")).when(emailService).sendPasswordResetEmail(anyString(), anyString());
        doThrow(new RuntimeException("mail down")).when(emailService).sendVerificationEmail(anyString(), anyString());
    }

    @Test
    @DisplayName("忘記密碼：寄信失敗時，已註冊與未註冊的回應相同")
    void forgotPasswordDoesNotRevealAccount() throws Exception {
        String email = createUser(true).getEmail();

        assertThat(okBody("/api/auth/forgot-password", email)).isEqualTo(okBody("/api/auth/forgot-password", UNKNOWN_EMAIL));
        verify(emailService).sendPasswordResetEmail(eq(email), anyString());
    }

    @Test
    @DisplayName("重寄驗證信：寄信失敗時，未驗證與未註冊的回應相同")
    void resendVerificationDoesNotRevealAccount() throws Exception {
        String email = createUser(false).getEmail();

        assertThat(okBody("/api/auth/resend-verification", email)).isEqualTo(okBody("/api/auth/resend-verification", UNKNOWN_EMAIL));
        verify(emailService).sendVerificationEmail(eq(email), anyString());
    }

    @Test
    @DisplayName("註冊：寄信失敗時不留下帳號，使用者可以重新註冊")
    void registerRollsBack() throws Exception {
        String email = "register-mail-down@example.test";

        send("/api/auth/register", "{\"email\":\"%s\",\"password\":\"Passw0rd1\",\"displayName\":\"新人\"}".formatted(email))
                .andExpect(status().isInternalServerError());

        assertThat(userRepository.existsByEmail(email)).isFalse();
    }

    private String okBody(String path, String email) throws Exception {
        return send(path, "{\"email\":\"%s\"}".formatted(email))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private ResultActions send(String path, String json) throws Exception {
        // 每次用不同 IP，避免觸發 RateLimitFilter
        return mvc.perform(post(path).header("X-Forwarded-For", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }
}
