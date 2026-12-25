package com.linguamastery.api.service;

import com.linguamastery.api.dto.StudyResultRequest;
import com.linguamastery.api.dto.WordResponse;
import com.linguamastery.api.model.User;
import com.linguamastery.api.model.Word;
import com.linguamastery.api.model.WordBook;
import com.linguamastery.api.repository.UserRepository;
import com.linguamastery.api.repository.WordBookRepository;
import com.linguamastery.api.repository.WordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class StudyService {

    private static final int STUDY_BATCH_SIZE = 10;

    private final WordRepository wordRepository;
    private final WordBookRepository wordBookRepository;
    private final UserRepository userRepository;
    private final StatsService statsService;
    private final ProficiencyService proficiencyService;
    private final WordResponseMapper wordResponseMapper;

    @Transactional(readOnly = true)
    public List<WordResponse> getStudyWords(String email, Long bookId) {
        User user = getUser(email);
        WordBook book = wordBookRepository.findById(bookId)
                .orElseThrow(() -> new IllegalArgumentException("單字本不存在"));

        if (!book.getUser().getId().equals(user.getId())) {
            throw new SecurityException("無權限操作此資源");
        }

        return wordResponseMapper.toResponses(user.getId(), bookId,
                wordRepository.findRandomWordsByBookId(bookId, STUDY_BATCH_SIZE));
    }

    @Transactional
    public void recordResult(String email, StudyResultRequest request) {
        User user = lockUser(email);
        Word word = wordRepository.findById(request.getWordId())
                .orElseThrow(() -> new IllegalArgumentException("單字不存在"));

        if (!word.getBook().getUser().getId().equals(user.getId())) {
            throw new SecurityException("無權限操作此資源");
        }

        statsService.recordAnswer(user, word, request.getCorrect());
        proficiencyService.updateStatus(user, word, request.getCorrect());
    }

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
