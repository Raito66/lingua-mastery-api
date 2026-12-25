package com.linguamastery.api.service;

import com.linguamastery.api.model.User;
import com.linguamastery.api.model.UserWordStatus;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.repository.UserWordStatusRepository;
import com.linguamastery.api.repository.WordReviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProficiencyService {

    private static final int STREAK_FOR_FAMILIAR = 3;  // 連續答對幾次升為「已熟悉」
    private static final int INTERVAL_FOR_MASTERED = 21; // SRS 間隔幾天升為「已精通」

    private final UserWordStatusRepository statusRepository;
    private final WordReviewRepository reviewRepository;

    /** 回傳更新後的熟練度等級。呼叫前要先鎖住使用者，同時作答才不會重複新增 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int updateStatus(User user, Word word, boolean correct) {
        UserWordStatus status = statusRepository
                .findByUserIdAndWordId(user.getId(), word.getId())
                .orElseGet(() -> {
                    UserWordStatus s = new UserWordStatus();
                    s.setUser(user);
                    s.setWord(word);
                    return s;
                });

        int originalLevel = status.getLevel();

        if (correct) {
            status.setCorrectStreak(status.getCorrectStreak() + 1);

            // 第一次答對：未學習 → 學習中
            if (originalLevel == 0) {
                status.setLevel(1);
            }
            // 連續答對 3 次：學習中 → 已熟悉
            if (status.getCorrectStreak() >= STREAK_FOR_FAMILIAR && status.getLevel() < 2) {
                status.setLevel(2);
            }
            // SRS 間隔超過 21 天：已熟悉 → 已精通
            // 注意：只在「本次答題前已是已熟悉」時才檢查，避免同一次答題從 1 跳到 3
            if (originalLevel >= 2) {
                reviewRepository.findByUserIdAndWordId(user.getId(), word.getId())
                        .ifPresent(review -> {
                            if (review.getInterval() >= INTERVAL_FOR_MASTERED) {
                                status.setLevel(3);
                            }
                        });
            }
        } else {
            status.setCorrectStreak(0);
            if (originalLevel == 0) {
                // 第一次答錯：仍標記為學習中
                status.setLevel(1);
            } else if (originalLevel >= 2) {
                // 已熟悉/已精通答錯 → 退回學習中
                status.setLevel(1);
            }
        }

        return statusRepository.save(status).getLevel();
    }
}
