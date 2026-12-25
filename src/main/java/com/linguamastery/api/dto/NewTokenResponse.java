package com.linguamastery.api.dto;

/** 改密碼或登出其他裝置後，舊 token 全部失效，回傳新 token 讓目前這台裝置維持登入 */
public record NewTokenResponse(String message, String token) {
}
