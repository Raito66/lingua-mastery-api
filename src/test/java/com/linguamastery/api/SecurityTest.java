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
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityTest extends IntegrationTest {

    private static final String OLD_PASSWORD = "OldPassw0rd";
    private static final String NEW_PASSWORD = "NewPassw0rd";

    @Autowired
    private JwtTokenProvider tokenProvider;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private TransactionTemplate transaction;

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
    @DisplayName("登入次數限制：在正式站以 Cloudflare 提供的 IP 計算，不同人不共用上限，也不能改標頭繞過")
    void rateLimitUsesCloudflareIp() throws Exception {
        String attacker = UUID.randomUUID().toString();
        String proxy = UUID.randomUUID().toString(); // 所有人經過同一台代理，X-Forwarded-For 最後一個都相同

        for (int i = 0; i < 5; i++) {
            loginFrom(attacker, "10.0.0." + i + ", " + proxy).andExpect(status().isBadRequest());
        }

        loginFrom(attacker, "10.0.0.99, " + proxy).andExpect(status().isTooManyRequests());
        loginFrom(attacker, UUID.randomUUID().toString()).andExpect(status().isTooManyRequests());
        loginFrom(UUID.randomUUID().toString(), proxy).andExpect(status().isBadRequest());
    }

    private ResultActions loginFrom(String cloudflareIp, String forwardedFor) throws Exception {
        return mvc.perform(post("/api/auth/login").header("CF-Connecting-IP", cloudflareIp)
                .header("X-Forwarded-For", forwardedFor).contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    @Test
    @DisplayName("資料庫存不了的字元回 400，不是伺服器錯誤")
    void nullCharacterIsBadRequest() throws Exception {
        String token = tokenOf(createUserWithPassword());

        mvc.perform(get("/api/auth/verify").param("token", "a\u0000")).andExpect(status().isBadRequest());
        json(authorized(post("/api/books"), token), "{\"name\":\"a\\u0000b\",\"language\":\"ENGLISH\"}")
                .andExpect(status().isBadRequest());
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
    @DisplayName("登出其他裝置：每按一次，之前的登入都失效，只有按的那台繼續，密碼不變")
    void logoutOthersRevokesOldTokens() throws Exception {
        User owner = createUserWithPassword();
        String phone = tokenOf(owner);
        String laptop = tokenOf(owner);

        String afterFirst = logoutOthers(laptop);
        String afterSecond = logoutOthers(afterFirst);

        for (String revoked : new String[]{phone, laptop, afterFirst}) {
            mvc.perform(authorized(get("/api/books"), revoked)).andExpect(status().isUnauthorized());
        }
        mvc.perform(authorized(get("/api/books"), afterSecond)).andExpect(status().isOk());

        String login = json(post("/api/auth/login"), "10.0.9.1",
                "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(owner.getEmail(), OLD_PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(authorized(get("/api/books"), JsonPath.read(login, "$.token"))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("登出其他裝置：被登出的裝置就算到了該換發的時間，也拿不到新 token")
    void revokedTokenIsNotRenewed() throws Exception {
        User owner = createUserWithPassword();
        String stolen = tokenOf(owner);
        logoutOthers(tokenOf(owner));

        clock.plusDays(2);

        mvc.perform(authorized(get("/api/books"), stolen))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("X-New-Token"));
    }

    @Test
    @DisplayName("登出其他裝置：同時有人在改名稱，不會讓被登出的裝置又能用")
    void concurrentProfileUpdateDoesNotUndoLogoutOthers() throws Exception {
        User owner = createUserWithPassword();
        String stolen = tokenOf(owner);
        AtomicReference<String> current = new AtomicReference<>();

        transaction.executeWithoutResult(tx -> {
            User loadedBefore = userRepository.findByEmail(owner.getEmail()).orElseThrow();
            current.set(inAnotherThread(() -> logoutOthers(stolen)).join());
            loadedBefore.setDisplayName("新名稱");
        });

        assertThat(userRepository.findByEmail(owner.getEmail()).orElseThrow().getDisplayName()).isEqualTo("新名稱");
        mvc.perform(authorized(get("/api/books"), stolen)).andExpect(status().isUnauthorized());
        mvc.perform(authorized(get("/api/books"), current.get())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("登出其他裝置：送出時密碼剛好改掉，舊的登入拿不到新 token")
    void logoutOthersDoesNotReviveLoginRevokedMeanwhile() throws Exception {
        User owner = createUserWithPassword();
        String stolen = tokenOf(owner);
        AtomicReference<CompletableFuture<Integer>> logout = new AtomicReference<>();

        transaction.executeWithoutResult(tx -> {
            User changing = userRepository.findWithLockByEmail(owner.getEmail()).orElseThrow();
            logout.set(inAnotherThread(() -> mvc.perform(authorized(post("/api/profile/logout-others"), stolen))
                    .andReturn().getResponse().getStatus()));
            assertThatThrownBy(() -> logout.get().get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            changing.setPassword(passwordEncoder.encode(NEW_PASSWORD));
        });

        assertThat(logout.get().get(10, TimeUnit.SECONDS)).isEqualTo(401);
        String saved = userRepository.findByEmail(owner.getEmail()).orElseThrow().getPassword();
        assertThat(passwordEncoder.matches(NEW_PASSWORD, saved)).isTrue();
    }

    @Test
    @DisplayName("帳號和密碼都分大小寫")
    void credentialsAreCaseSensitive() throws Exception {
        String email = createUserWithPassword().getEmail();
        String login = "{\"email\":\"%s\",\"password\":\"%s\"}";

        json(post("/api/auth/login"), login.formatted(email.toUpperCase(), OLD_PASSWORD)).andExpect(status().isUnauthorized());
        json(post("/api/auth/login"), login.formatted(email, OLD_PASSWORD.toLowerCase())).andExpect(status().isUnauthorized());
        json(post("/api/auth/login"), login.formatted(email, OLD_PASSWORD)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("忘記密碼、重寄驗證信：同時有人改密碼，不會把密碼改回舊的")
    void mailRequestsDoNotUndoPasswordChange() throws Exception {
        for (String path : List.of("/api/auth/forgot-password", "/api/auth/resend-verification")) {
            User owner = createUserWithPassword();
            owner.setEmailVerified(false);
            userRepository.save(owner);
            AtomicReference<CompletableFuture<ResultActions>> request = new AtomicReference<>();

            transaction.executeWithoutResult(tx -> {
                User changing = userRepository.findWithLockByEmail(owner.getEmail()).orElseThrow();
                request.set(inAnotherThread(() -> json(post(path), "{\"email\":\"%s\"}".formatted(owner.getEmail()))));
                assertThatThrownBy(() -> request.get().get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
                changing.setPassword(passwordEncoder.encode(NEW_PASSWORD));
            });

            request.get().get(10, TimeUnit.SECONDS).andExpect(status().isOk());
            String saved = userRepository.findByEmail(owner.getEmail()).orElseThrow().getPassword();
            assertThat(passwordEncoder.matches(NEW_PASSWORD, saved)).as(path).isTrue();
        }
    }

    private static <T> CompletableFuture<T> inAnotherThread(Callable<T> action) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return action.call();
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    private String logoutOthers(String token) throws Exception {
        String response = mvc.perform(authorized(post("/api/profile/logout-others"), token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.token");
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
        return tokenProvider.generateToken(owner.getEmail(), owner.getLoginStamp());
    }

    private String requestResetToken(User owner) throws Exception {
        json(post("/api/auth/forgot-password"), "{\"email\":\"%s\"}".formatted(owner.getEmail())).andExpect(status().isOk());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(emailService, timeout(5000)).sendPasswordResetEmail(eq(owner.getEmail()), token.capture());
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
