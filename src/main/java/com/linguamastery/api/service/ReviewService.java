package com.linguamastery.api.service;

import com.linguamastery.api.dto.BookReviewStats;
import com.linguamastery.api.dto.Creature;
import com.linguamastery.api.dto.ReviewResultResponse;
import com.linguamastery.api.dto.WordResponse;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.model.WordReview;
import com.linguamastery.api.repository.UserRepository;
import com.linguamastery.api.repository.WordBookRepository;
import com.linguamastery.api.repository.WordRepository;
import com.linguamastery.api.repository.WordReviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReviewService {

    private static final int MAX_DUE_PER_SESSION = 20;
    /** 達成今日目標後，每次「繼續背單字」多給幾個新單字 */
    private static final int EXTRA_NEW_WORDS = 10;

    private final WordReviewRepository reviewRepository;
    private final WordRepository wordRepository;
    private final WordBookRepository wordBookRepository;
    private final UserRepository userRepository;
    private final StatsService statsService;
    private final ProficiencyService proficiencyService;
    private final WordResponseMapper wordResponseMapper;
    private final Clock clock;

    /** 取得本次複習單字（到期複習 + 今日目標內的新單字）；keepGoing 表示今天的都做完後，再多給一些新單字 */
    @Transactional(readOnly = true)
    public List<WordResponse> getReviewWords(String email, Long bookId, boolean keepGoing) {
        User user = getUser(email);
        WordBook book = wordBookRepository.findById(bookId)
                .orElseThrow(() -> new IllegalArgumentException("單字本不存在"));

        if (!book.getUser().getEmail().equals(email)) {
            throw new IllegalStateException("無權限操作此資源");
        }

        // 先取到期的複習單字
        List<WordReview> dueReviews = reviewRepository.findDueByUserIdAndBookId(
                user.getId(), bookId, LocalDate.now(clock),
                PageRequest.of(0, MAX_DUE_PER_SESSION));

        List<Word> result = new ArrayList<>();
        dueReviews.stream().map(WordReview::getWord).forEach(result::add);

        // 剩餘名額填入今日目標還沒學的新單字
        long learnedToday = countNewLearnedToday(user.getId()).getOrDefault(bookId, 0L);
        int newSlots = (int) Math.min(user.getDailyNewGoal() - learnedToday, MAX_DUE_PER_SESSION - result.size());
        if (keepGoing && result.isEmpty() && newSlots <= 0) {
            newSlots = EXTRA_NEW_WORDS;
        }
        if (newSlots > 0) {
            result.addAll(wordRepository.findNewWordsForReview(bookId, user.getId(), PageRequest.of(0, newSlots)));
        }

        return wordResponseMapper.toResponses(user.getId(), bookId, result);
    }

    /** 提交複習結果，依 SM-2 演算法更新排程，回傳餵食前後的生物 */
    @Transactional
    public ReviewResultResponse submitReview(String email, Long wordId, boolean correct) {
        User user = lockUser(email);
        Word word = wordRepository.findById(wordId)
                .orElseThrow(() -> new IllegalArgumentException("單字不存在"));

        if (!word.getBook().getUser().getEmail().equals(email)) {
            throw new IllegalStateException("無權限操作此資源");
        }

        Creature before = wordResponseMapper.toResponse(user.getId(), word).getCreature();

        WordReview review = reviewRepository.findByUserIdAndWordId(user.getId(), wordId)
                .orElseGet(() -> {
                    WordReview r = new WordReview();
                    r.setUser(user);
                    r.setWord(word);
                    r.setNextReviewAt(LocalDate.now(clock));
                    r.setFirstReviewedOn(LocalDate.now(clock));
                    return r;
                });

        // 要在更新排程之前：「已精通」看的是這次作答前的間隔
        int level = proficiencyService.updateStatus(user, word, correct);
        applySM2(review, correct);
        reviewRepository.save(review);

        statsService.recordAnswer(user, word, correct);
        return new ReviewResultResponse(before, Creature.of(wordId, level, false));
    }

    /** 取得所有單字本的今日複習統計 */
    @Transactional(readOnly = true)
    public List<BookReviewStats> getReviewStats(String email) {
        User user = getUser(email);
        List<WordBook> books = wordBookRepository.findByUserIdOrderByCreatedAtDesc(user.getId());

        List<Long> bookIds = books.stream().map(WordBook::getId).collect(Collectors.toList());

        if (bookIds.isEmpty()) {
            return List.of();
        }

        // 批次取得到期數、新單字數與今天已學數，各只打一次 DB
        Map<Long, Long> dueMap = toCountMap(
                reviewRepository.countDueByBookForUser(user.getId(), LocalDate.now(clock)));
        Map<Long, Long> newMap = toCountMap(
                wordRepository.countNewWordsByBookIdsForUser(bookIds, user.getId()));
        Map<Long, Long> learnedMap = countNewLearnedToday(user.getId());

        return books.stream()
                .map(book -> {
                    long dueCount = dueMap.getOrDefault(book.getId(), 0L);
                    long newLeft = Math.max(0, user.getDailyNewGoal() - learnedMap.getOrDefault(book.getId(), 0L));
                    long newCount = Math.min(newMap.getOrDefault(book.getId(), 0L), newLeft);
                    return new BookReviewStats(book.getId(), book.getName(), dueCount, newCount);
                })
                .filter(stats -> stats.getDueCount() > 0 || stats.getNewCount() > 0)
                .toList();
    }

    // ── SM-2 演算法 ──────────────────────────────────────────────────────────

    private void applySM2(WordReview review, boolean correct) {
        if (correct) {
            int nextInterval;
            if (review.getRepetitions() == 0) {
                nextInterval = 1;
            } else if (review.getRepetitions() == 1) {
                nextInterval = 6;
            } else {
                nextInterval = (int) Math.round(review.getInterval() * review.getEaseFactor());
                // EaseFactor 只在 repetitions >= 2 時調整（符合 SM-2 標準規格）
                review.setEaseFactor(Math.max(1.3, review.getEaseFactor() + 0.1));
            }
            review.setInterval(nextInterval);
            review.setRepetitions(review.getRepetitions() + 1);
        } else {
            review.setInterval(1);
            review.setRepetitions(0);
            review.setEaseFactor(Math.max(1.3, review.getEaseFactor() - 0.2));
        }

        review.setNextReviewAt(LocalDate.now(clock).plusDays(review.getInterval()));
        review.setLastReviewedAt(LocalDateTime.now());
    }

    /** 今天每本單字本已學的新單字數 */
    private Map<Long, Long> countNewLearnedToday(Long userId) {
        return toCountMap(reviewRepository.countNewLearnedByBookForUser(userId, LocalDate.now(clock)));
    }

    private static Map<Long, Long> toCountMap(List<Object[]> rows) {
        Map<Long, Long> map = new HashMap<>();
        rows.forEach(row -> map.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue()));
        return map;
    }

    // ── 共用 ──────────────────────────────────────────────────────────────────

    /** 鎖住使用者：同一個人同時送出的作答要排隊，否則會重複新增複習排程 */
    private User lockUser(String email) {
        return userRepository.findWithLockByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("使用者不存在"));
    }

    private User getUser(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("使用者不存在"));
    }
}
