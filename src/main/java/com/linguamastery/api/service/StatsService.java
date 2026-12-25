package com.linguamastery.api.service;

import com.linguamastery.api.dto.BookStatsResponse;
import com.linguamastery.api.dto.StatsResponse;
import com.linguamastery.api.dto.StreakResponse;
import com.linguamastery.api.model.DailyRecord;
import com.linguamastery.api.model.StudyLog;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.repository.DailyRecordRepository;
import com.linguamastery.api.repository.StudyLogRepository;
import com.linguamastery.api.repository.UserRepository;
import com.linguamastery.api.repository.UserWordStatusRepository;
import com.linguamastery.api.repository.WordBookRepository;
import com.linguamastery.api.repository.WordRepository;
import com.linguamastery.api.repository.WordReviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class StatsService {

    private final StudyLogRepository studyLogRepository;
    private final UserRepository userRepository;
    private final DailyRecordRepository dailyRecordRepository;
    private final WordBookRepository wordBookRepository;
    private final WordRepository wordRepository;
    private final UserWordStatusRepository userWordStatusRepository;
    private final WordReviewRepository wordReviewRepository;
    private final Clock clock;

    @Transactional(readOnly = true)
    public StatsResponse getStats(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("使用者不存在"));

        long total = studyLogRepository.countByUserId(user.getId());
        long correct = studyLogRepository.countCorrectByUserId(user.getId());
        double accuracy = total > 0 ? Math.round((double) correct / total * 10000.0) / 100.0 : 0.0;

        StatsResponse stats = new StatsResponse();
        stats.setTotalStudied(total);
        stats.setTotalCorrect(correct);
        stats.setAccuracy(accuracy);
        return stats;
    }

    @Transactional(readOnly = true)
    public StreakResponse getStreak(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("使用者不存在"));

        int todayCount = dailyRecordRepository
                .findByUserIdAndDate(user.getId(), LocalDate.now(clock))
                .map(DailyRecord::getWordsStudied)
                .orElse(0);

        List<DailyRecord> records = dailyRecordRepository.findByUserIdOrderByDateDesc(user.getId());

        int streak = 0;
        // 今天還沒練習時，從昨天開始算連續天數，避免昨天以前的紀錄被清零
        LocalDate expected = todayCount > 0 ? LocalDate.now(clock) : LocalDate.now(clock).minusDays(1);
        for (DailyRecord record : records) {
            if (record.getDate().equals(expected)) {
                streak++;
                expected = expected.minusDays(1);
            } else if (record.getDate().isBefore(expected)) {
                break;
            }
        }

        // 作答時間以伺服器時區存放，要把台灣時間的今天 0 點換算過去再比較
        LocalDateTime todayStart = LocalDate.now(clock).atStartOfDay(clock.getZone())
                .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        long todayWords = studyLogRepository.countDistinctWordsSince(user.getId(), todayStart);
        long todayNewWords = wordReviewRepository.countByUserIdAndFirstReviewedOn(user.getId(), LocalDate.now(clock));

        return new StreakResponse(streak, todayCount, todayWords, todayNewWords);
    }

    @Transactional(readOnly = true)
    public BookStatsResponse getBookStats(String email, Long bookId) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("使用者不存在"));

        WordBook book = wordBookRepository.findById(bookId)
                .orElseThrow(() -> new IllegalArgumentException("單字本不存在"));
        if (!book.getUser().getId().equals(user.getId())) {
            throw new SecurityException("無權限操作此資源");
        }

        long totalWords = wordRepository.countByBookId(bookId);
        long totalStudied = studyLogRepository.countByUserIdAndBookId(user.getId(), bookId);
        long totalCorrect = studyLogRepository.countCorrectByUserIdAndBookId(user.getId(), bookId);
        double accuracy = totalStudied > 0 ? Math.round((double) totalCorrect / totalStudied * 10000.0) / 100.0 : 0.0;

        List<Object[]> levelCounts = userWordStatusRepository.countByLevelForUserAndBook(user.getId(), bookId);
        Map<Integer, Long> levelMap = new HashMap<>();
        for (Object[] row : levelCounts) {
            levelMap.put((Integer) row[0], (Long) row[1]);
        }
        long learning = levelMap.getOrDefault(1, 0L);
        long familiar = levelMap.getOrDefault(2, 0L);
        long mastered = levelMap.getOrDefault(3, 0L);
        long notLearned = Math.max(0, totalWords - learning - familiar - mastered);

        BookStatsResponse response = new BookStatsResponse();
        response.setTotalWords(totalWords);
        response.setTotalStudied(totalStudied);
        response.setTotalCorrect(totalCorrect);
        response.setAccuracy(accuracy);
        response.setNotLearned(notLearned);
        response.setLearning(learning);
        response.setFamiliar(familiar);
        response.setMastered(mastered);
        return response;
    }

    /** 閃卡、選擇題、複習每答一題都要呼叫，學習次數、正確率和今日學習都從這裡來（每日筆數用原子性 upsert，並發安全） */
    @Transactional
    public void recordAnswer(User user, Word word, boolean correct) {
        StudyLog log = new StudyLog();
        log.setUser(user);
        log.setWord(word);
        log.setCorrect(correct);
        studyLogRepository.save(log);
        dailyRecordRepository.upsertDailyRecord(user.getId(), LocalDate.now(clock));
    }
}
