package com.linguamastery.api;

import com.linguamastery.api.model.User;
import com.linguamastery.api.model.WordBook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BookStatsAccessTest extends IntegrationTest {

    @Test
    @DisplayName("只有擁有者能看單字本統計")
    void onlyOwnerCanSeeStats() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        createWord(book, "猫");

        mvc.perform(get("/api/stats/book/{id}", book.getId()).with(user(owner.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalWords").value(1));
        mvc.perform(get("/api/stats/book/{id}", book.getId()).with(user(createUser(true).getEmail())))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("單字本不存在時回 400，與其他 API 一致")
    void missingBook() throws Exception {
        mvc.perform(get("/api/stats/book/{id}", Long.MAX_VALUE).with(user(createUser(true).getEmail())))
                .andExpect(status().isBadRequest());
    }
}
