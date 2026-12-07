package com.popcon.review.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.member.security.LoginMember;
import com.popcon.review.service.ReportService;
import com.popcon.review.service.ReviewException;
import com.popcon.review.service.ReviewService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;

/**
 * [C] 행사 리뷰·신고 API.
 * 목록·작성 가능 여부(GET /api/events/{id}/reviews/**)는 비회원 공개, 쓰기·신고는 로그인 회원 (SecurityConfig 기존 규칙).
 * TODO(확인 필요): 리뷰·신고 기능 ID와 경로를 설계서와 맞출 것.
 */
@RestController
public class ReviewApiController {

    private final ReviewService reviewService;
    private final ReportService reportService;

    public ReviewApiController(ReviewService reviewService, ReportService reportService) {
        this.reviewService = reviewService;
        this.reportService = reportService;
    }

    /** rating은 소수로 받아 정수인지 본다. Integer로 받으면 Jackson이 3.5를 3으로 잘라 저장했다 */
    public record ReviewForm(BigDecimal rating, String content) {
    }

    public record ReportForm(String targetType, Long targetId, String reasonCode, String detail) {
    }

    /** 리뷰 목록 기본 크기. size가 없거나 1보다 작아도 이 값을 쓴다 (공통 기본 12가 아님) */
    static final int DEFAULT_PAGE_SIZE = 10;

    @GetMapping("/api/events/{eventId}/reviews")
    public ReviewService.ReviewPage list(@PathVariable("eventId") long eventId,
                                         @RequestParam(name = "page", defaultValue = "1") int page,
                                         @RequestParam(name = "size", defaultValue = "0") int size,
                                         @AuthenticationPrincipal LoginMember member) {
        return reviewService.list(eventId, member == null ? null : member.getMemberId(), reviewPage(page, size));
    }

    /** [BBB-8] 잘못된 size(0, 음수)는 리뷰 기본 10개, 너무 크면 공통 상한으로 줄인다 */
    static PageRequest reviewPage(int page, int size) {
        return new PageRequest(page, size, DEFAULT_PAGE_SIZE);
    }

    @GetMapping("/api/events/{eventId}/reviews/eligibility")
    public ReviewService.Eligibility eligibility(@PathVariable("eventId") long eventId,
                                                @AuthenticationPrincipal LoginMember member) {
        return reviewService.eligibility(eventId, member == null ? null : member.getMemberId());
    }

    @PostMapping("/api/events/{eventId}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewService.ReviewView write(@PathVariable("eventId") long eventId, @RequestBody ReviewForm form,
                                          @AuthenticationPrincipal LoginMember member) {
        return reviewService.write(eventId, requireLogin(member), wholeRating(form.rating()), form.content());
    }

    @PutMapping("/api/events/{eventId}/reviews/{reviewId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@PathVariable("eventId") long eventId, @PathVariable("reviewId") long reviewId,
                       @RequestBody ReviewForm form, @AuthenticationPrincipal LoginMember member) {
        reviewService.update(eventId, reviewId, requireLogin(member), wholeRating(form.rating()), form.content());
    }

    @DeleteMapping("/api/events/{eventId}/reviews/{reviewId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable("eventId") long eventId, @PathVariable("reviewId") long reviewId,
                       @AuthenticationPrincipal LoginMember member) {
        reviewService.delete(eventId, reviewId, requireLogin(member));
    }

    /** 행사·리뷰 신고. targetType = EVENT | REVIEW, reasonCode = SPAM | ABUSE | FALSE_INFO | COPYRIGHT | ETC */
    @PostMapping("/api/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public void report(@RequestBody ReportForm form, @AuthenticationPrincipal LoginMember member) {
        reportService.report(requireLogin(member), form.targetType(), form.targetId(), form.reasonCode(),
                form.detail());
    }

    @ExceptionHandler(ReviewException.class)
    public ResponseEntity<Map<String, String>> handle(ReviewException error) {
        return ResponseEntity.status(error.getStatus()).body(Map.of("message", error.getMessage()));
    }

    /** 정수가 아닌 별점(3.5 등)은 400. 범위(1~5)는 ReviewService가 본다 */
    static Integer wholeRating(BigDecimal rating) {
        if (rating == null) {
            return null;
        }
        try {
            return rating.intValueExact();
        } catch (ArithmeticException e) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, "별점은 1~5점으로 골라 주세요.");
        }
    }

    private static long requireLogin(LoginMember member) {
        if (member == null) {
            throw new ReviewException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        }
        return member.getMemberId();
    }
}
