package com.linguamastery.api.security;

import com.linguamastery.api.model.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Date;

@Component
public class JwtTokenProvider {

    private static final String STAMP_CLAIM = "pwd"; // 名稱沿用舊版，之前發出的 token 才能繼續用
    /** 使用中的 token 每天最多換發一次 */
    private static final long RENEW_AFTER_MS = Duration.ofDays(1).toMillis();

    private final SecretKey key;
    private final long expirationMs;
    private final Clock clock;

    public JwtTokenProvider(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.expiration-ms}") long expirationMs,
            Clock clock) {
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("jwt.secret 長度不足，HS256 至少需要 32 個字元（目前：" +
                    secret.getBytes(StandardCharsets.UTF_8).length + " bytes）");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
        this.clock = clock;
    }

    /** token 帶有 {@link User#getLoginStamp()} 的雜湊，改密碼或登出其他裝置後，之前發出的 token 就會失效 */
    public String generateToken(String email, String loginStamp) {
        long now = clock.millis();
        return Jwts.builder()
                .subject(email)
                .claim(STAMP_CLAIM, Sha256.hex(loginStamp))
                .issuedAt(new Date(now))
                .expiration(new Date(now + expirationMs))
                .signWith(key)
                .compact();
    }

    public String getEmailFromToken(String token) {
        return parse(token).getSubject();
    }

    public boolean matchesLoginStamp(String token, String loginStamp) {
        return Sha256.hex(loginStamp).equals(parse(token).get(STAMP_CLAIM));
    }

    /** 發出超過一天就該換新的，讓持續使用的人不會被登出；舊版效期較短的 token 也會因此延長 */
    public boolean needsRenewal(String token) {
        return parse(token).getExpiration().getTime() < clock.millis() + expirationMs - RENEW_AFTER_MS;
    }

    public boolean validateToken(String token) {
        try {
            parse(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
