package com.linguamastery.api;

import com.jayway.jsonpath.JsonPath;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class QuizOptionsTest extends IntegrationTest {

    @Test
    @DisplayName("意思重疊的翻譯不會出現在同一題，正確答案的位置也對")
    void optionsNeverShareAMeaning() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        List<String> comeAndGo = List.of("來；去；在（尊敬語）", "來；去；在（尊敬語，較正式）", "來；去（謙讓語）");
        List<String> punctual = List.of("準時的", "迅速地；準時地");
        List<String> yes = List.of("是；好的", "是的；那樣");
        List.of(comeAndGo, punctual, yes, List.of("貓", "狗", "魚")).forEach(group -> group.forEach(t -> create(book, t)));

        String json = mvc.perform(get("/api/quiz/" + book.getId()).with(user(owner.getEmail())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        List<Map<String, Object>> questions = JsonPath.read(json, "$");
        assertThat(questions).hasSize(10).allSatisfy(q -> {
            List<String> options = JsonPath.read(q, "$.options");
            assertThat(options).hasSize(4);
            assertThat(options.get((Integer) q.get("correctIndex"))).isEqualTo(q.get("word"));
            assertThat(options).filteredOn(comeAndGo::contains).hasSizeLessThan(2);
            assertThat(options).filteredOn(punctual::contains).hasSizeLessThan(2);
            assertThat(options).filteredOn(yes::contains).hasSizeLessThan(2);
        });
    }

    @Test
    @DisplayName("單字本的字太少時，用其他單字本的字補足選項")
    void fillsOptionsFromOtherBooks() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner);
        create(book, "貓");
        WordBook other = createBook(owner);
        List.of("狗", "魚", "鳥").forEach(t -> create(other, t));

        mvc.perform(get("/api/quiz/" + book.getId()).with(user(owner.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].options", containsInAnyOrder("貓", "狗", "魚", "鳥")));
    }

    /** 單字和翻譯同名，方便對答案 */
    private void create(WordBook book, String translation) {
        Word word = createWord(book, translation);
        assertThat(word.getTranslation()).isEqualTo(word.getWord());
    }
}
