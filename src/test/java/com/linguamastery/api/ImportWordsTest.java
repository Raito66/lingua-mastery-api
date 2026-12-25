package com.linguamastery.api;

import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.model.WordLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImportWordsTest extends IntegrationTest {

    @Test
    @DisplayName("等級與單字本語言不符的那幾行不匯入，其餘照常匯入")
    void rejectsLevelOfOtherLanguage() throws Exception {
        User owner = createUser(true);
        WordBook book = createBook(owner); // 日文單字本
        String csv = """
                word,reading,translation,example,level
                猫,ねこ,貓,,JLPT_N5
                犬,いぬ,狗,,TOEIC_300
                鳥,とり,鳥,,
                """;

        mvc.perform(multipart("/api/books/{id}/words/import", book.getId())
                        .file(new MockMultipartFile("file", "words.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                        .with(user(owner.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(2))
                .andExpect(jsonPath("$.failed").value(1))
                .andExpect(jsonPath("$.errors[0]").value("第 3 行：等級 TOEIC_300 與單字本語言不符"));

        assertThat(wordRepository.findByBookIdOrderByCreatedAtDesc(book.getId()))
                .extracting(Word::getWord, Word::getLevel)
                .containsExactlyInAnyOrder(tuple("猫", WordLevel.JLPT_N5), tuple("鳥", null));
    }
}
