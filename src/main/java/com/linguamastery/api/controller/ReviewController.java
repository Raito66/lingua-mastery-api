package com.linguamastery.api.controller;

import com.linguamastery.api.dto.BookReviewStats;
import com.linguamastery.api.dto.ReviewResultRequest;
import com.linguamastery.api.dto.ReviewResultResponse;
import com.linguamastery.api.dto.WordResponse;
import com.linguamastery.api.service.ReviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/review")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    /** 取得所有單字本的今日複習統計（用於首頁顯示徽章） */
    @GetMapping("/stats")
    public ResponseEntity<List<BookReviewStats>> getStats(
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(reviewService.getReviewStats(userDetails.getUsername()));
    }

    /** 取得指定單字本的今日複習單字（到期 + 新單字）；keepGoing=true 時，達成今日目標後仍會再給新單字。
     * v1.0.7 以前的 App 不會送這個參數，也沒有「繼續背」按鈕，所以沒送時當作 true，才不會學完目標就卡住 */
    @GetMapping("/{bookId}")
    public ResponseEntity<List<WordResponse>> getReviewWords(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long bookId,
            @RequestParam(defaultValue = "true") boolean keepGoing) {
        return ResponseEntity.ok(reviewService.getReviewWords(userDetails.getUsername(), bookId, keepGoing));
    }

    /** 提交複習結果，依 SM-2 更新下次複習排程，回傳餵食前後的生物 */
    @PostMapping("/result")
    public ResponseEntity<ReviewResultResponse> submitReview(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody ReviewResultRequest request) {
        return ResponseEntity.ok(reviewService.submitReview(
                userDetails.getUsername(), request.getWordId(), request.getCorrect()));
    }
}
