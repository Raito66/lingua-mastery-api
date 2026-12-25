package com.linguamastery.api.dto;

import com.linguamastery.api.model.Language;

/** 可加入的內建單字本；added 表示使用者目前已擁有 */
public record BuiltinBookResponse(String key, String name, Language language, int wordCount, String source, boolean added) {
}
