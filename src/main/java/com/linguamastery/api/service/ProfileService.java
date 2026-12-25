package com.linguamastery.api.service;

import com.linguamastery.api.dto.ChangePasswordRequest;
import com.linguamastery.api.dto.DailyGoalRequest;
import com.linguamastery.api.dto.NewTokenResponse;
import com.linguamastery.api.dto.ProfileRequest;
import com.linguamastery.api.dto.ProfileResponse;
import com.linguamastery.api.model.User;
import com.linguamastery.api.repository.UserRepository;
import com.linguamastery.api.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class ProfileService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;

    @Transactional(readOnly = true)
    public ProfileResponse getProfile(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("用戶不存在"));
        return toResponse(user);
    }

    @Transactional
    public ProfileResponse updateProfile(String email, ProfileRequest request) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("用戶不存在"));
        user.setDisplayName(request.getDisplayName().trim());
        userRepository.save(user);
        return toResponse(user);
    }

    @Transactional
    public ProfileResponse updateDailyGoal(String email, DailyGoalRequest request) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("用戶不存在"));
        user.setDailyNewGoal(request.getDailyNewGoal());
        userRepository.save(user);
        return toResponse(user);
    }

    private static ProfileResponse toResponse(User user) {
        return new ProfileResponse(user.getEmail(), user.getDisplayName(), user.getDailyNewGoal());
    }

    @Transactional
    public NewTokenResponse changePassword(String email, ChangePasswordRequest request) {
        User user = userRepository.findWithLockByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("用戶不存在"));
        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw new IllegalArgumentException("目前密碼不正確");
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPassword())) {
            throw new IllegalArgumentException("新密碼不能與目前密碼相同");
        }
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        user.setResetToken(null); // 先前寄出的重設連結一併作廢
        user.setResetTokenExpiry(null);
        userRepository.save(user);
        return newToken("密碼已更新", user);
    }

    @Transactional
    public NewTokenResponse logoutOthers(String email, String loginStamp) {
        User user = userRepository.findWithLockByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("用戶不存在"));
        if (!user.getLoginStamp().equals(loginStamp)) { // 等待鎖定時已改密碼或被別台登出，不能再發新 token
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        user.signOutEverywhere();
        userRepository.save(user);
        return newToken("其他裝置已登出", user);
    }

    private NewTokenResponse newToken(String message, User user) {
        return new NewTokenResponse(message, jwtTokenProvider.generateToken(user.getEmail(), user.getLoginStamp()));
    }
}
