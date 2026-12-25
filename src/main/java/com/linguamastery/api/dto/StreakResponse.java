package com.linguamastery.api.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class StreakResponse {
    private int streak;
    private int todayCount;      // 今天作答幾次
    private long todayWords;     // 今天背了幾個不同的單字（複習、閃卡、選擇題都算）
    private long todayNewWords;  // 其中在複習裡第一次學的
}
