package com.linguamastery.api.service;

import com.linguamastery.api.dto.ChangePasswordRequest;
import com.linguamastery.api.dto.DailyGoalRequest;
import com.linguamastery.api.dto.PasswordChangedResponse;
import com.linguamastery.api.dto.ProfileRequest;
import com.linguamastery.api.dto.ProfileResponse;
import com.linguamastery.api.model.User;
import com.linguamastery.api.repository.UserRepository;
import com.linguamastery.api.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    public PasswordChangedResponse changePassword(String email, ChangePasswordRequest request) {
        User user = userRepository.findByEmail(email)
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
        return new PasswordChangedResponse("密碼已更新",
                jwtTokenProvider.generateToken(user.getEmail(), user.getPassword()));
    }
}
