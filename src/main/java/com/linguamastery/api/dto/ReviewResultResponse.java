package com.linguamastery.api.dto;

/** 餵食前後的生物，前端據此顯示進化或退化 */
public record ReviewResultResponse(Creature before, Creature after) {
}
