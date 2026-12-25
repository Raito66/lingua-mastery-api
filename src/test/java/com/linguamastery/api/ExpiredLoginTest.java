package com.linguamastery.api;

import com.linguamastery.api.model.User;
import com.linguamastery.api.security.JwtTokenProvider;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Date;
import java.util.HexFormat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExpiredLoginTest extends IntegrationTest {

    private static final String NEW_TOKEN = "X-New-Token";

    @Autowired
    private JwtTokenProvider tokenProvider;
    @Value("${jwt.secret}")
    private String secret;
    @Value("${app.url}")
    private String appUrl;

    @Test
    @DisplayName("登入有效時可用，未登入或帳號已不存在回 401")
    void missingLoginReturns401() throws Exception {
        openBooks(tokenOf(createUser(true))).andExpect(status().isOk());
        mvc.perform(get("/api/books")).andExpect(status().isUnauthorized());
        openBooks(tokenProvider.generateToken("gone@example.test", "unused")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("90 天沒使用才會被登出")
    void loginExpiresAfterNinetyDaysWithoutUse() throws Exception {
        String token = tokenOf(createUser(true));

        clock.plusDays(89);
        openBooks(token).andExpect(status().isOk());
        clock.plusDays(2);
        openBooks(token).andExpect(status().isUnauthorized()).andExpect(header().doesNotExist(NEW_TOKEN));
    }

    @Test
    @DisplayName("持續使用會自動換發，超過 90 天也不用重新登入；一天內不重複換發")
    void loginIsRenewedWhileInUse() throws Exception {
        String token = tokenOf(createUser(true));
        openBooks(token).andExpect(status().isOk()).andExpect(header().doesNotExist(NEW_TOKEN));

        for (int i = 0; i < 4; i++) {
            clock.plusDays(60);
            token = openBooks(token).andExpect(status().isOk()).andReturn().getResponse().getHeader(NEW_TOKEN);
            openBooks(token).andExpect(status().isOk()).andExpect(header().doesNotExist(NEW_TOKEN));
        }
    }

    @Test
    @DisplayName("更版前發出、效期較短的登入，第一次使用就會延長")
    void shorterLoginFromOlderVersionIsExtended() throws Exception {
        User owner = createUser(true);
        // 照 v1.0.7 的格式自己組，格式改掉時才測得出來
        byte[] passwordHash = MessageDigest.getInstance("SHA-256")
                .digest(owner.getPassword().getBytes(StandardCharsets.UTF_8));
        String old = Jwts.builder()
                .subject(owner.getEmail())
                .claim("pwd", HexFormat.of().formatHex(passwordHash))
                .issuedAt(Date.from(clock.instant()))
                .expiration(Date.from(clock.instant().plus(Duration.ofDays(30))))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .compact();

        String renewed = openBooks(old).andExpect(status().isOk()).andReturn().getResponse().getHeader(NEW_TOKEN);

        clock.plusDays(60);
        openBooks(renewed).andExpect(status().isOk());
    }

    @Test
    @DisplayName("網頁讀得到換發的 token（跨網域要另外開放標頭）")
    void renewalHeaderIsReadableByWeb() throws Exception {
        mvc.perform(get("/api/books").header(HttpHeaders.ORIGIN, appUrl)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenOf(createUser(true))))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, NEW_TOKEN));
    }

    private String tokenOf(User owner) {
        return tokenProvider.generateToken(owner.getEmail(), owner.getLoginStamp());
    }

    private ResultActions openBooks(String token) throws Exception {
        return mvc.perform(get("/api/books").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }
}
