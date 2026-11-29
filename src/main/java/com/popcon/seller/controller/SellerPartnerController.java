package com.popcon.seller.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.seller.dto.SellerDtos.DailyClick;
import com.popcon.seller.dto.SellerDtos.EventOption;
import com.popcon.seller.dto.SellerDtos.ProductRequest;
import com.popcon.seller.dto.SellerDtos.ProductResponse;
import com.popcon.seller.dto.SellerDtos.SellerRequest;
import com.popcon.seller.dto.SellerDtos.SellerResponse;
import com.popcon.seller.service.SellerService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * [E-01][E-02][E-03] 판매처 관계자 API. /api/partner/** 는 SecurityConfig가 ROLE_PARTNER만 통과시키고,
 * SELLER 유형·소유자 검증은 SellerService가 DB로 다시 한다.
 */
@RestController
@RequestMapping("/api/partner/seller")
public class SellerPartnerController {

    private final SellerService service;

    public SellerPartnerController(SellerService service) {
        this.service = service;
    }

    /** 아직 만들지 않았으면 204 */
    @GetMapping
    public ResponseEntity<SellerResponse> mySeller(@AuthenticationPrincipal LoginMember member) {
        SellerResponse seller = service.mySeller(SellerControllers.memberId(member));
        return seller == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(seller);
    }

    @PutMapping
    public SellerResponse save(@AuthenticationPrincipal LoginMember member, @RequestBody SellerRequest request) {
        return service.saveSeller(SellerControllers.memberId(member), request);
    }

    @GetMapping("/products")
    public List<ProductResponse> products(@AuthenticationPrincipal LoginMember member) {
        return service.myProducts(SellerControllers.memberId(member));
    }

    @PostMapping("/products")
    public ProductResponse create(@AuthenticationPrincipal LoginMember member, @RequestBody ProductRequest request) {
        return service.createProduct(SellerControllers.memberId(member), request);
    }

    @PutMapping("/products/{linkId}")
    public ProductResponse update(@AuthenticationPrincipal LoginMember member, @PathVariable("linkId") long linkId,
                                  @RequestBody ProductRequest request) {
        return service.updateProduct(SellerControllers.memberId(member), linkId, request);
    }

    @GetMapping("/products/{linkId}/clicks")
    public List<DailyClick> clicks(@AuthenticationPrincipal LoginMember member, @PathVariable("linkId") long linkId) {
        return service.dailyClicks(SellerControllers.memberId(member), linkId);
    }

    @GetMapping("/events")
    public List<EventOption> searchEvents(@AuthenticationPrincipal LoginMember member,
                                          @RequestParam(name = "q", defaultValue = "") String keyword) {
        return service.searchEvents(SellerControllers.memberId(member), keyword);
    }
}
