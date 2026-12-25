package com.linguamastery.api.service;

import com.linguamastery.api.dto.WordResponse;
import com.linguamastery.api.model.UserWordStatus;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.repository.UserWordStatusRepository;
import com.linguamastery.api.repository.WordReviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 把單字加上該使用者的熟練度與生物狀態 */
@Component
@RequiredArgsConstructor
public class WordResponseMapper {

    private final UserWordStatusRepository statusRepository;
    private final WordReviewRepository reviewRepository;
    private final Clock clock;

    /** 同一本單字本的多個單字，狀態一次查完避免 N+1 */
    public List<WordResponse> toResponses(Long userId, Long bookId, List<Word> words) {
        Map<Long, Integer> levels = statusRepository.findByUserIdAndBookId(userId, bookId).stream()
                .collect(Collectors.toMap(s -> s.getWord().getId(), UserWordStatus::getLevel));
        Set<Long> dueWordIds = reviewRepository.findDueWordIds(userId, bookId, LocalDate.now(clock));

        return words.stream()
                .map(w -> WordResponse.from(w, levels.getOrDefault(w.getId(), 0), dueWordIds.contains(w.getId())))
                .toList();
    }

    public WordResponse toResponse(Long userId, Word word) {
        int level = statusRepository.findByUserIdAndWordId(userId, word.getId())
                .map(UserWordStatus::getLevel).orElse(0);
        boolean due = reviewRepository.findByUserIdAndWordId(userId, word.getId())
                .map(r -> !r.getNextReviewAt().isAfter(LocalDate.now(clock))).orElse(false);
        return WordResponse.from(word, level, due);
    }
}
