package com.linguamastery.api;

import com.linguamastery.api.dto.Creature;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CreatureTest extends IntegrationTest {

    private User owner;
    private WordBook book;
    private Word word;

    @BeforeEach
    void createEgg() {
        owner = createUser(true);
        book = createBook(owner);
        word = createWord(book, "猫");
    }

    @Test
    @DisplayName("還沒複習過的單字是蛋，不會餓")
    void startsAsEgg() throws Exception {
        expectCreature("/api/books/{id}/words", 0, false);
        expectCreature("/api/review/{id}", 0, false);
        expectCreature("/api/study/{id}", 0, false);
    }

    @Test
    @DisplayName("餵食後孵化並吃飽，到複習日又餓")
    void hatchesAndGetsHungryAgain() throws Exception {
        feed(true).andExpect(jsonPath("$.before.emoji").value("🥚"))
                .andExpect(jsonPath("$.before.stage").value(0))
                .andExpect(jsonPath("$.after.stage").value(1))
                .andExpect(jsonPath("$.after.hungry").value(false));
        expectCreature("/api/books/{id}/words", 1, false);

        clock.plusDays(1);
        expectCreature("/api/books/{id}/words", 1, true);
        expectCreature("/api/review/{id}", 1, true);
        expectCreature("/api/study/{id}", 1, true);
        feed(true).andExpect(jsonPath("$.before.hungry").value(true))
                .andExpect(jsonPath("$.after.hungry").value(false));
    }

    @Test
    @DisplayName("按時餵食會一路進化到傳說，答錯退回幼體")
    void evolvesThenRegresses() throws Exception {
        int[] expectedStages = {1, 1, 2, 2, 3};
        int[] intervals = {1, 6, 15, 39, 0}; // SM-2 排出的下次複習天數
        for (int i = 0; i < expectedStages.length; i++) {
            feed(true).andExpect(jsonPath("$.after.stage").value(expectedStages[i]));
            clock.plusDays(intervals[i]);
        }
        feed(false).andExpect(jsonPath("$.before.stage").value(3))
                .andExpect(jsonPath("$.after.stage").value(1));
        expectCreature("/api/books/{id}/words", 1, false);
    }

    @Test
    @DisplayName("同一個單字各階段都有圖案，蛋看不出會孵出什麼")
    void everyStageHasEmoji() {
        for (long id = 1; id <= 50; id++) {
            assertThat(Creature.of(id, 0, false).emoji()).isEqualTo("🥚");
            assertThat(new String[]{Creature.of(id, 1, false).emoji(), Creature.of(id, 2, false).emoji(),
                    Creature.of(id, 3, false).emoji()}).doesNotHaveDuplicates().doesNotContain("🥚").allMatch(e -> !e.isBlank());
        }
    }

    private ResultActions feed(boolean correct) throws Exception {
        return mvc.perform(post("/api/review/result").with(user(owner.getEmail()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"wordId\":%d,\"correct\":%b}".formatted(word.getId(), correct)))
                .andExpect(status().isOk());
    }

    private void expectCreature(String path, int stage, boolean hungry) throws Exception {
        mvc.perform(get(path, book.getId()).with(user(owner.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].proficiencyLevel").value(stage))
                .andExpect(jsonPath("$[0].creature.stage").value(stage))
                .andExpect(jsonPath("$[0].creature.hungry").value(hungry))
                .andExpect(jsonPath("$[0].creature.emoji").value(Creature.of(word.getId(), stage, hungry).emoji()));
    }
}
