package com.linguamastery.api.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;

@Entity
@DynamicUpdate // 只寫入有改的欄位，同時改名稱才不會把密碼或登入版本改回舊的
@Table(name = "users")
@Data
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified = false;

    @Column(name = "verification_token")
    private String verificationToken;

    @Column(name = "verification_token_expiry")
    private LocalDateTime verificationTokenExpiry;

    @Column(name = "reset_token")
    private String resetToken;

    @Column(name = "reset_token_expiry")
    private LocalDateTime resetTokenExpiry;

    @Column(name = "display_name", length = 50)
    private String displayName;

    private static final int DEFAULT_DAILY_NEW_GOAL = 10;

    /** 每本單字本每天要學幾個新單字；沒設定過為 null，用預設值 */
    @Column(name = "daily_new_goal")
    private Integer dailyNewGoal;

    public int getDailyNewGoal() {
        return dailyNewGoal == null ? DEFAULT_DAILY_NEW_GOAL : dailyNewGoal;
    }

    /** 按「登出其他裝置」會加 1；沒按過為 null */
    @Column(name = "login_version")
    private Integer loginVersion;

    public void signOutEverywhere() {
        loginVersion = loginVersion == null ? 1 : loginVersion + 1;
    }

    /** 改密碼或登出其他裝置後會改變，token 記的值不同就失效 */
    public String getLoginStamp() {
        return loginVersion == null ? password : password + "#" + loginVersion;
    }

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
