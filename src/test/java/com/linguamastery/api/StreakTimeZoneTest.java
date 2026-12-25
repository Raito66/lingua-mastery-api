package com.linguamastery.api;

import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class StreakTimeZoneTest extends IntegrationTest {

    @Test
    @DisplayName("以台灣時間換日：晚上與隔天早上 8 點前練習，算連續兩天")
    void dayChangesAtTaipeiMidnight() throws Exception {
        User owner = createUser(true);
        Word word = createWord(createBook(owner), "猫");

        clock.set("2026-01-01T12:00:00Z"); // 台灣 1/1 20:00
        study(owner, word);
        expectStreak(owner, 1, 1);

        clock.set("2026-01-01T23:00:00Z"); // 台灣 1/2 07:00，UTC 仍是 1/1
        expectStreak(owner, 1, 0);
        study(owner, word);
        expectStreak(owner, 2, 1);
    }

    private void study(User owner, Word word) throws Exception {
        mvc.perform(post("/api/study/result").with(user(owner.getEmail()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"wordId\":%d,\"correct\":true}".formatted(word.getId())))
                .andExpect(status().isOk());
    }

    private void expectStreak(User owner, int streak, int todayCount) throws Exception {
        mvc.perform(get("/api/stats/streak").with(user(owner.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.streak").value(streak))
                .andExpect(jsonPath("$.todayCount").value(todayCount));
    }
}
