package com.popcon.recommend.controller;

import com.popcon.recommend.service.RecommendException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** [R] 추천 영역 API의 사용자용 오류를 {"message": ...}로 돌려준다 */
@RestControllerAdvice(assignableTypes = {PreferenceController.class, RecommendationController.class,
        TasteTournamentController.class})
public class RecommendExceptionAdvice {

    @ExceptionHandler(RecommendException.class)
    public ResponseEntity<Map<String, String>> handle(RecommendException e) {
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", e.getMessage()));
    }
}
