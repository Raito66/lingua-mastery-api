package com.linguamastery.api.config;

import com.linguamastery.api.security.RateLimiter;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Refill;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import static com.linguamastery.api.security.RateLimiter.max;

/** 由 SecurityConfig 排在 CORS 之後、驗證登入之前：網頁看得到 429 的訊息，也不必先查資料庫 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    /** 先確認只有數字和冒號，InetAddress 才不會拿去查 DNS */
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F.]*:[0-9a-fA-F:.]*");

    // 全部請求：每 IP 平均每秒 20 次，短時間最多 300 次，避免一個來源拖垮整個服務
    private final RateLimiter all = new RateLimiter(Bandwidth.classic(300, Refill.greedy(20, Duration.ofSeconds(1))));
    // 同時進行的請求：每 IP 最多 20 個，避免一個來源用光記憶體和執行緒
    private static final int MAX_ACTIVE = 20;
    private final Map<String, Integer> active = new ConcurrentHashMap<>();
    private final RateLimiter login = new RateLimiter(max(5, Duration.ofMinutes(1)));
    private final RateLimiter register = new RateLimiter(max(3, Duration.ofMinutes(10)), max(20, Duration.ofDays(1)));
    // 忘記密碼 / 重寄驗證信
    private final RateLimiter email = new RateLimiter(max(3, Duration.ofMinutes(10)), max(10, Duration.ofDays(1)));
    // 改密碼：避免登入狀態被盜用時拿來猜目前密碼
    private final RateLimiter password = new RateLimiter(max(5, Duration.ofMinutes(1)));

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        // 用解碼後的路徑比對，否則 /api/auth/%6Cogin 這種寫法會繞過限流
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);

        RateLimiter limiter = switch (path) {
            case "/api/auth/login" -> login;
            case "/api/auth/register" -> register;
            case "/api/auth/forgot-password", "/api/auth/resend-verification" -> email;
            case "/api/profile/password" -> password;
            default -> null;
        };

        String client = clientOf(getClientIp(request));
        if (!all.tryUse(client) || (limiter != null && !limiter.tryUse(client))) {
            reject(response);
            return;
        }
        try {
            if (active.merge(client, 1, Integer::sum) > MAX_ACTIVE) {
                reject(response);
            } else {
                chain.doFilter(request, response);
            }
        } finally {
            active.computeIfPresent(client, (key, count) -> count == 1 ? null : count - 1);
        }
    }

    private static void reject(HttpServletResponse response) throws IOException {
        response.setStatus(429);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"message\":\"請求過於頻繁，請稍後再試\"}");
    }

    /** 一般使用者就能拿到一整段 IPv6（/64），所以整段算同一個來源，否則換位址就能繞過上限 */
    private static String clientOf(String ip) {
        if (!IPV6.matcher(ip).matches()) return ip;
        try {
            return HexFormat.of().formatHex(InetAddress.getByName(ip).getAddress(), 0, 8);
        } catch (UnknownHostException | IndexOutOfBoundsException e) { // 後者是 IPv4 寫成 IPv6 格式，會被轉回 4 bytes
            return ip;
        }
    }

    /**
     * 取得客戶端真實 IP。
     * Render 前面是 Cloudflare，會填入 CF-Connecting-IP；客戶端自己帶這個標頭會被 Cloudflare 擋下（403），無法偽造。
     * X-Forwarded-For 的最後一個 IP 可能是 Cloudflare 的，全部使用者會共用同一個次數上限，所以只當備用。
     */
    private String getClientIp(HttpServletRequest request) {
        String cloudflare = request.getHeader("CF-Connecting-IP");
        if (cloudflare != null && !cloudflare.isBlank()) {
            return cloudflare.trim();
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] ips = forwarded.split(",");
            // 最後一個 IP 由最近的受信任代理附加，防止客戶端偽造 header 繞過限流
            return ips[ips.length - 1].trim();
        }
        return request.getRemoteAddr();
    }
}
