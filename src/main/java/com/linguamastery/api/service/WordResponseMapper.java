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
    private final BuiltinBookService builtinBookService;
    private final Clock clock;

    /** 同一本單字本的多個單字，狀態一次查完避免 N+1 */
    public List<WordResponse> toResponses(Long userId, Long bookId, List<Word> words) {
        Map<Long, Integer> levels = statusRepository.findLevelsByUserIdAndBookId(userId, bookId).stream()
                .collect(Collectors.toMap(row -> (Long) row[0], row -> (Integer) row[1]));
        Set<Long> dueWordIds = reviewRepository.findDueWordIds(userId, bookId, LocalDate.now(clock));

        return words.stream()
                .map(w -> toResponse(w, levels.getOrDefault(w.getId(), 0), dueWordIds.contains(w.getId())))
                .toList();
    }

    public WordResponse toResponse(Long userId, Word word) {
        int level = statusRepository.findByUserIdAndWordId(userId, word.getId())
                .map(UserWordStatus::getLevel).orElse(0);
        boolean due = reviewRepository.findByUserIdAndWordId(userId, word.getId())
                .map(r -> !r.getNextReviewAt().isAfter(LocalDate.now(clock))).orElse(false);
        return toResponse(word, level, due);
    }

    private WordResponse toResponse(Word word, int level, boolean due) {
        WordResponse response = WordResponse.from(word, level, due);
        response.setExample(builtinBookService.exampleFor(word));
        return response;
    }
}
