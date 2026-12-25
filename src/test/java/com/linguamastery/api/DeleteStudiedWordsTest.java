package com.linguamastery.api;

import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.repository.StudyLogRepository;
import com.linguamastery.api.repository.UserWordStatusRepository;
import com.linguamastery.api.repository.WordReviewRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DeleteStudiedWordsTest extends IntegrationTest {

    @Autowired
    private StudyLogRepository studyLogRepository;
    @Autowired
    private WordReviewRepository wordReviewRepository;
    @Autowired
    private UserWordStatusRepository userWordStatusRepository;

    private User owner;
    private WordBook book;
    private Word cat;
    private Word dog;

    @BeforeEach
    void studyTwoWords() throws Exception {
        owner = createUser(true);
        book = createBook(owner);
        cat = createWord(book, "猫");
        dog = createWord(book, "犬");
        for (Word word : new Word[]{cat, dog}) {
            submit("/api/study/result", word);
            submit("/api/review/result", word);
        }
        assertHasHistory(cat, true);
        assertHasHistory(dog, true);
    }

    @Test
    @DisplayName("刪除練習過的單字，只清掉該單字的紀錄")
    void deletesSingleWord() throws Exception {
        mvc.perform(delete("/api/words/{id}", cat.getId()).with(user(owner.getEmail())))
                .andExpect(status().isNoContent());

        assertThat(wordRepository.existsById(cat.getId())).isFalse();
        assertHasHistory(cat, false);
        assertThat(wordRepository.existsById(dog.getId())).isTrue();
        assertHasHistory(dog, true);
        assertThat(studyLogRepository.countByUserIdAndBookId(owner.getId(), book.getId())).isEqualTo(2); // 閃卡、複習各一次
    }

    @Test
    @DisplayName("批次刪除練習過的單字")
    void deletesWordsInBatch() throws Exception {
        mvc.perform(delete("/api/words/batch").with(user(owner.getEmail()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[%d,%d]".formatted(cat.getId(), dog.getId())))
                .andExpect(status().isNoContent());

        assertThat(wordRepository.countByBookId(book.getId())).isZero();
        assertThat(studyLogRepository.countByUserId(owner.getId())).isZero();
    }

    @Test
    @DisplayName("刪除含有練習過單字的單字本，不影響其他單字本")
    void deletesBook() throws Exception {
        Word bird = createWord(createBook(owner), "鳥");
        submit("/api/study/result", bird);
        submit("/api/review/result", bird);

        mvc.perform(delete("/api/books/{id}", book.getId()).with(user(owner.getEmail())))
                .andExpect(status().isNoContent());

        assertThat(wordBookRepository.existsById(book.getId())).isFalse();
        assertThat(wordRepository.countByBookId(book.getId())).isZero();
        assertHasHistory(cat, false);
        assertThat(wordRepository.existsById(bird.getId())).isTrue();
        assertHasHistory(bird, true);
        assertThat(studyLogRepository.countByUserId(owner.getId())).isEqualTo(2); // 閃卡、複習各一次
    }

    @Test
    @DisplayName("別人批次刪除會被擋下，單字與紀錄都保留")
    void otherUserCannotDelete() throws Exception {
        mvc.perform(delete("/api/words/batch").with(user(createUser(true).getEmail()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[%d]".formatted(cat.getId())))
                .andExpect(status().isForbidden());

        assertThat(wordRepository.existsById(cat.getId())).isTrue();
        assertHasHistory(cat, true);
    }

    private void submit(String path, Word word) throws Exception {
        mvc.perform(post(path).with(user(owner.getEmail()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"wordId\":%d,\"correct\":true}".formatted(word.getId())))
                .andExpect(status().is2xxSuccessful());
    }

    private void assertHasHistory(Word word, boolean expected) {
        assertThat(wordReviewRepository.findByUserIdAndWordId(owner.getId(), word.getId()).isPresent()).isEqualTo(expected);
        assertThat(userWordStatusRepository.findByUserIdAndWordId(owner.getId(), word.getId()).isPresent()).isEqualTo(expected);
    }
}
