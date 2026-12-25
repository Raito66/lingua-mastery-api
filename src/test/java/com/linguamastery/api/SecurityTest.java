package com.linguamastery.api;

import com.jayway.jsonpath.JsonPath;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.security.JwtTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityTest extends IntegrationTest {

    private static final String OLD_PASSWORD = "OldPassw0rd";
    private static final String NEW_PASSWORD = "NewPassw0rd";

    @Autowired
    private JwtTokenProvider tokenProvider;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    @DisplayName("登入次數限制：網址改用編碼寫法也算在同一個限制內")
    void encodedPathDoesNotBypassRateLimit() throws Exception {
        String ip = UUID.randomUUID().toString();
        String[] paths = {"/api/auth/login", "/api/auth/%6Cogin", "/api/%61uth/login", "/api/auth/log%69n", "/api/auth/login"};

        for (String path : paths) {
            json(post(URI.create(path)), ip, "{}").andExpect(status().isBadRequest());
        }

        json(post(URI.create("/api/auth/%6Cogin")), ip, "{}").andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("改密碼次數有限制")
    void changePasswordIsRateLimited() throws Exception {
        String ip = UUID.randomUUID().toString();
        String token = tokenOf(createUserWithPassword());
        String body = changePasswordBody("Wr0ngPassword");

        for (int i = 0; i < 5; i++) {
            json(authorized(put("/api/profile/password"), token), ip, body).andExpect(status().isBadRequest());
        }

        json(authorized(put("/api/profile/password"), token), ip, body).andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("改密碼後，其他地方的登入失效，目前這台用新 token 繼續")
    void changePasswordRevokesOldTokens() throws Exception {
        User owner = createUserWithPassword();
        String oldToken = tokenOf(owner);

        String response = json(authorized(put("/api/profile/password"), oldToken), changePasswordBody(OLD_PASSWORD))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        mvc.perform(authorized(get("/api/books"), oldToken)).andExpect(status().isUnauthorized());
        mvc.perform(authorized(get("/api/books"), JsonPath.read(response, "$.token"))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("重設密碼：資料庫只存雜湊，連結只能用一次，之前的登入失效")
    void resetPasswordRevokesOldTokens() throws Exception {
        User owner = createUserWithPassword();
        String oldToken = tokenOf(owner);
        String resetToken = requestResetToken(owner);
        String body = "{\"token\":\"%s\",\"password\":\"%s\"}".formatted(resetToken, NEW_PASSWORD);

        assertThat(userRepository.findByEmail(owner.getEmail()).orElseThrow().getResetToken()).isNotEqualTo(resetToken);
        json(post("/api/auth/reset-password"), body).andExpect(status().isOk());
        json(post("/api/auth/reset-password"), body).andExpect(status().isBadRequest());
        mvc.perform(authorized(get("/api/books"), oldToken)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("改密碼後，先前寄出的重設連結作廢")
    void changePasswordCancelsResetLink() throws Exception {
        User owner = createUserWithPassword();
        String resetToken = requestResetToken(owner);

        json(authorized(put("/api/profile/password"), tokenOf(owner)), changePasswordBody(OLD_PASSWORD)).andExpect(status().isOk());

        json(post("/api/auth/reset-password"), "{\"token\":\"%s\",\"password\":\"An0therPass\"}".formatted(resetToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("密碼超過 BCrypt 上限會被擋下，中文字以位元組計算")
    void rejectsPasswordLongerThanBcryptLimit() throws Exception {
        String body = "{\"email\":\"long-password@example.test\",\"displayName\":\"新人\",\"password\":\"%s\"}";

        json(post("/api/auth/register"), body.formatted("a1".repeat(37))).andExpect(status().isBadRequest());
        json(post("/api/auth/register"), body.formatted("a1" + "密".repeat(24))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("密碼太長，最多 72 個英數字元"));
        json(post("/api/auth/register"), body.formatted("a1".repeat(36))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("過大的 JSON、過長的例句、格式錯誤都回 400，路徑不存在回 404，方法不支援回 405")
    void rejectsBadRequests() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        String word = "{\"word\":\"猫\",\"translation\":\"貓\",\"language\":\"JAPANESE\",\"example\":\"%s\"}";

        json(post("/api/auth/reset-password"), "{\"token\":\"%s\"}".formatted("x".repeat(300_000)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("請求格式錯誤"));
        json(post("/api/books/{id}/words", book.getId()).with(user(owner.getEmail())), word.formatted("字".repeat(2001)))
                .andExpect(status().isBadRequest());
        json(post("/api/books/{id}/words", book.getId()).with(user(owner.getEmail())), word.formatted("字".repeat(2000)))
                .andExpect(status().isOk());
        json(post("/api/auth/login"), "{").andExpect(status().isBadRequest());
        json(post("/api/books/{id}/words/import", book.getId()).with(user(owner.getEmail())), "{}")
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/nope").with(user(owner.getEmail()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/auth/login").header("X-Forwarded-For", UUID.randomUUID().toString()))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    @DisplayName("CSV 匯入：過長的欄位顯示原因，不回傳 SQL 內容")
    void importHidesDatabaseErrors() throws Exception {
        User owner = createUser(true);
        String csv = "word,reading,translation\n" + "字".repeat(256) + ",a,b\n猫,ねこ,貓\u0000咪\n犬,いぬ,狗\n";

        mvc.perform(multipart("/api/books/{id}/words/import", createBook(owner).getId())
                        .file(new MockMultipartFile("file", "words.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                        .with(user(owner.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(1))
                .andExpect(jsonPath("$.errors[0]").value("第 2 行：單字、讀音、翻譯最多 255 個字"))
                .andExpect(jsonPath("$.errors[1]").value("第 3 行：儲存失敗"));
    }

    private User createUserWithPassword() {
        User owner = createUser(true);
        owner.setPassword(passwordEncoder.encode(OLD_PASSWORD));
        return userRepository.save(owner);
    }

    private String tokenOf(User owner) {
        return tokenProvider.generateToken(owner.getEmail(), owner.getPassword());
    }

    private String requestResetToken(User owner) throws Exception {
        json(post("/api/auth/forgot-password"), "{\"email\":\"%s\"}".formatted(owner.getEmail())).andExpect(status().isOk());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(eq(owner.getEmail()), token.capture());
        return token.getValue();
    }

    private String changePasswordBody(String currentPassword) {
        return "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(currentPassword, NEW_PASSWORD);
    }

    private MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private ResultActions json(MockHttpServletRequestBuilder request, String body) throws Exception {
        return json(request, UUID.randomUUID().toString(), body);
    }

    private ResultActions json(MockHttpServletRequestBuilder request, String ip, String body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-For", ip).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
