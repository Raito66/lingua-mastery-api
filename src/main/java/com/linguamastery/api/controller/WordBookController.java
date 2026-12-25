package com.linguamastery.api.controller;

import com.linguamastery.api.dto.BuiltinBookResponse;
import com.linguamastery.api.dto.BuiltinWordResponse;
import com.linguamastery.api.dto.WordBookRequest;
import com.linguamastery.api.dto.WordBookResponse;
import com.linguamastery.api.service.BuiltinBookService;
import com.linguamastery.api.service.WordBookService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/books")
@RequiredArgsConstructor
public class WordBookController {

    private final WordBookService wordBookService;
    private final BuiltinBookService builtinBookService;

    @GetMapping
    public ResponseEntity<List<WordBookResponse>> getBooks(@AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(wordBookService.getBooks(userDetails.getUsername()));
    }

    @PostMapping
    public ResponseEntity<WordBookResponse> createBook(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody WordBookRequest request) {
        return ResponseEntity.ok(wordBookService.createBook(userDetails.getUsername(), request));
    }

    /** 內建單字本清單 */
    @GetMapping("/builtin")
    public ResponseEntity<List<BuiltinBookResponse>> getBuiltinBooks(@AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(builtinBookService.list(userDetails.getUsername()));
    }

    /** 預覽內建單字本的前幾個單字 */
    @GetMapping("/builtin/{key}/words")
    public ResponseEntity<List<BuiltinWordResponse>> previewBuiltinBook(@PathVariable String key) {
        return ResponseEntity.ok(builtinBookService.preview(key));
    }

    /** 把內建單字本加入自己的帳號 */
    @PostMapping("/builtin/{key}")
    public ResponseEntity<WordBookResponse> addBuiltinBook(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable String key) {
        return ResponseEntity.ok(builtinBookService.add(userDetails.getUsername(), key));
    }

    @PutMapping("/{id}")
    public ResponseEntity<WordBookResponse> updateBook(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long id,
            @Valid @RequestBody WordBookRequest request) {
        return ResponseEntity.ok(wordBookService.updateBook(userDetails.getUsername(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteBook(
            @AuthenticationPrincipal UserDetails userDetails,
            @PathVariable Long id) {
        wordBookService.deleteBook(userDetails.getUsername(), id);
        return ResponseEntity.noContent().build();
    }
}
