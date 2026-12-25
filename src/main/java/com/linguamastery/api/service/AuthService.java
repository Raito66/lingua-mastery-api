package com.linguamastery.api.service;

import com.linguamastery.api.dto.*;
import com.linguamastery.api.model.User;
import com.linguamastery.api.repository.UserRepository;
import com.linguamastery.api.security.JwtTokenProvider;
import com.linguamastery.api.security.RateLimiter;
import com.linguamastery.api.security.Sha256;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.linguamastery.api.security.RateLimiter.max;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final AuthenticationManager authenticationManager;
    private final EmailService emailService;
    private final BuiltinBookService builtinBookService;
    private final TaskExecutor taskExecutor;
    private final TransactionTemplate transaction;

    // 以下兩個限制防止換 IP 繞過 RateLimitFilter。上限要高於單一 IP 能用掉的次數，否則有人可以故意用完，害帳號主人不能登入或收信
    private final RateLimiter loginAttempts = new RateLimiter(max(100, Duration.ofMinutes(15))); // 單一 IP 最多 75 次
    private final RateLimiter mails = new RateLimiter(max(15, Duration.ofHours(1))); // 單一 IP 最多一天 10 次

    public MessageResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("此 Email 已被使用");
        }
        requireAllowed(mails, request.getEmail(), "寄信次數過多，請 1 小時後再試");

        String token = UUID.randomUUID().toString();

        User user = new User();
        user.setEmail(request.getEmail());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setDisplayName(request.getDisplayName().trim());
        user.setEmailVerified(false);
        user.setVerificationToken(token);
        user.setVerificationTokenExpiry(LocalDateTime.now().plusHours(24));
        userRepository.save(user);

        // 不放在同一個交易裡：寄信要連外部服務，變慢時會佔住資料庫連線，拖垮其他使用者
        try {
            emailService.sendVerificationEmail(user.getEmail(), token);
        } catch (RuntimeException e) {
            userRepository.delete(user); // 不留下收不到驗證信的帳號，使用者可以重新註冊
            throw e;
        }

        return new MessageResponse("驗證信已寄出，請查收 Email 完成驗證");
    }

    public AuthResponse login(LoginRequest request) {
        requireAllowed(loginAttempts, request.getEmail(), "登入失敗次數過多，請 15 分鐘後再試，或使用忘記密碼");
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword())
        );
        loginAttempts.reset(keyOf(request.getEmail()));

        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new IllegalArgumentException("用戶不存在"));

        if (!user.isEmailVerified()) {
            throw new IllegalStateException("EMAIL_NOT_VERIFIED");
        }

        String token = jwtTokenProvider.generateToken(user.getEmail(), user.getLoginStamp());
        return new AuthResponse(token, user.getEmail());
    }

    public MessageResponse verifyEmail(String token) {
        String email = transaction.execute(tx -> {
            User user = userRepository.findByVerificationToken(token)
                    .orElseThrow(() -> new IllegalArgumentException("無效的驗證連結"));

            if (user.getVerificationTokenExpiry().isBefore(LocalDateTime.now())) {
                throw new IllegalArgumentException("驗證連結已過期，請重新申請");
            }

            user.setEmailVerified(true);
            user.setVerificationToken(null);
            user.setVerificationTokenExpiry(null);
            return user.getEmail();
        });

        try {
            builtinBookService.addStarterBooks(email);
        } catch (RuntimeException e) {
            log.error("內建單字本加入失敗", e); // 帳號已驗證成功，之後仍可手動加入
        }

        return new MessageResponse("Email 驗證成功！請登入");
    }

    public MessageResponse resendVerification(ForgotPasswordRequest request) {
        requireAllowed(mails, request.getEmail(), "寄信次數過多，請 1 小時後再試");
        String token = UUID.randomUUID().toString();
        updateUser(request.getEmail(), user -> !user.isEmailVerified(), user -> {
            user.setVerificationToken(token);
            user.setVerificationTokenExpiry(LocalDateTime.now().plusHours(24));
        }).ifPresent(email -> sendInBackground(() -> emailService.sendVerificationEmail(email, token)));
        // 無論 Email 是否存在或已驗證，都回相同訊息（避免帳號列舉攻擊）
        return new MessageResponse("驗證信已重新寄出，請查收信箱");
    }

    public MessageResponse forgotPassword(ForgotPasswordRequest request) {
        requireAllowed(mails, request.getEmail(), "寄信次數過多，請 1 小時後再試");
        String token = UUID.randomUUID().toString();
        updateUser(request.getEmail(), user -> true, user -> {
            user.setResetToken(Sha256.hex(token)); // 只存雜湊，資料庫外洩時連結不能直接使用
            user.setResetTokenExpiry(LocalDateTime.now().plusMinutes(15));
        }).ifPresent(email -> sendInBackground(() -> emailService.sendPasswordResetEmail(email, token)));
        // 無論 Email 是否存在，都回相同訊息（避免帳號列舉攻擊）
        return new MessageResponse("若此 Email 已註冊，重設密碼連結將寄出");
    }

    @Transactional
    public MessageResponse resetPassword(ResetPasswordRequest request) {
        User user = userRepository.findByResetToken(Sha256.hex(request.getToken()))
                .orElseThrow(() -> new IllegalArgumentException("無效的重設連結"));

        if (user.getResetTokenExpiry().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("重設連結已過期（15 分鐘），請重新申請");
        }

        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setResetToken(null);
        user.setResetTokenExpiry(null);
        loginAttempts.reset(keyOf(user.getEmail()));

        return new MessageResponse("密碼重設成功，請重新登入");
    }

    /** 鎖住使用者再改，否則會把同時改掉的密碼或登出狀態寫回舊的。有改到才回傳 Email，寄信留到交易結束後 */
    private Optional<String> updateUser(String email, Predicate<User> condition, Consumer<User> change) {
        return transaction.execute(tx -> userRepository.findWithLockByEmail(email).filter(condition).map(user -> {
            change.accept(user);
            return user.getEmail();
        }));
    }

    /** 不管帳號存不存在都一樣計算，才不會透露 Email 有沒有註冊 */
    private static void requireAllowed(RateLimiter limiter, String email, String message) {
        if (!limiter.tryUse(keyOf(email))) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, message);
        }
    }

    private static String keyOf(String email) {
        return email.toLowerCase(Locale.ROOT);
    }

    /** 不等寄信結果，失敗只記 log：回傳錯誤或回應變慢，都等於告訴對方這個 Email 有註冊 */
    private void sendInBackground(Runnable send) {
        taskExecutor.execute(() -> {
            try {
                send.run();
            } catch (RuntimeException e) {
                log.error("郵件發送失敗", e);
            }
        });
    }
}
