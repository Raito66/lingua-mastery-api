package com.linguamastery.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class DailyGoalRequest {

    @NotNull(message = "請輸入每日目標")
    @Min(value = 1, message = "每日目標至少 1 個")
    @Max(value = 1000, message = "每日目標最多 1000 個")
    private Integer dailyNewGoal;
}
