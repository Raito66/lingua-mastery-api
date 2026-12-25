package com.linguamastery.api.config;

import com.fasterxml.jackson.core.StreamReadConstraints;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JacksonConfig {

    private static final long MAX_JSON_LENGTH = 256 * 1024;

    /** 限制 JSON 大小，避免有人送超大內容耗盡記憶體（檔案上傳另有 5MB 限制） */
    @Bean
    public Jackson2ObjectMapperBuilderCustomizer limitJsonLength() {
        return builder -> builder.postConfigurer(mapper -> mapper.getFactory().setStreamReadConstraints(
                StreamReadConstraints.builder().maxDocumentLength(MAX_JSON_LENGTH).build()));
    }
}
