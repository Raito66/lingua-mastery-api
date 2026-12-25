package com.linguamastery.api.dto;

/** 改密碼後舊 token 全部失效，回傳新 token 讓目前這台裝置維持登入 */
public record PasswordChangedResponse(String message, String token) {
}
