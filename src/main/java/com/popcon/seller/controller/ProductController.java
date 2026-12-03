package com.popcon.seller.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.security.LoginMember;
import com.popcon.seller.dto.SellerDtos.PublicProduct;
import com.popcon.seller.service.ProductService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * [E-03] 행사 상세 관련 상품(공개), 클릭 집계 후 외부 구매 페이지로 이동(공개),
 * [E-04] 상품 찜(로그인, /api/my/**).
 */
@RestController
public class ProductController {

    private final ProductService service;

    public ProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping("/api/events/{eventId}/products")
    public List<PublicProduct> eventProducts(@AuthenticationPrincipal LoginMember member,
                                             @PathVariable("eventId") long eventId) {
        return service.eventProducts(eventId, member == null ? null : member.getMemberId());
    }

    /** 화면의 상품 카드는 이 주소를 새 창으로 연다. 외부 주소는 판매처가 등록할 때 http/https만 받았다 */
    @GetMapping("/api/products/{linkId}/go")
    public ResponseEntity<Void> go(@PathVariable("linkId") long linkId, HttpServletRequest request) {
        String url = service.click(linkId, request.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.FOUND)
                .cacheControl(CacheControl.noStore())
                .location(URI.create(url))
                .build();
    }

    @GetMapping("/api/my/products/wishes")
    public PageResponse<PublicProduct> wishes(@AuthenticationPrincipal LoginMember member,
                                              @ModelAttribute PageRequest page) {
        return service.wishes(SellerControllers.memberId(member), page);
    }

    @PutMapping("/api/my/products/wishes/{linkId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void wish(@AuthenticationPrincipal LoginMember member, @PathVariable("linkId") long linkId) {
        service.wish(SellerControllers.activeMemberId(member), linkId);
    }

    @DeleteMapping("/api/my/products/wishes/{linkId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unwish(@AuthenticationPrincipal LoginMember member, @PathVariable("linkId") long linkId) {
        service.unwish(SellerControllers.activeMemberId(member), linkId);
    }
}
