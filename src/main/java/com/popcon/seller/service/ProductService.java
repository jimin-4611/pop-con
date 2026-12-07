package com.popcon.seller.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.mapper.EventMapper;
import com.popcon.seller.dto.SellerDtos.PublicProduct;
import com.popcon.seller.mapper.ProductMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * [E-03] 행사 상세 관련 상품과 클릭 집계, [E-04] 상품 찜.
 * 클릭은 /api/products/{id}/go 로 들어와 누적·일별 수를 올린 뒤 외부 주소로 보낸다.
 * 같은 IP가 같은 상품을 짧은 시간에 여러 번 눌러도 한 번만 센다 (ProductClickThrottle). 이동은 매번 한다.
 * TODO(확인 필요): IP를 바꿔 가며 누르는 봇 클릭까지 걸러낼지.
 */
@Service
public class ProductService {

    private final ProductMapper mapper;
    private final ProductClickThrottle clickThrottle;
    private final EventMapper eventMapper;

    public ProductService(ProductMapper mapper, ProductClickThrottle clickThrottle, EventMapper eventMapper) {
        this.mapper = mapper;
        this.clickThrottle = clickThrottle;
        this.eventMapper = eventMapper;
    }

    /** 행사 상세와 같은 기준(EventMapper.findById)으로 보이지 않는 행사면 404 */
    @Transactional(readOnly = true)
    public List<PublicProduct> eventProducts(long eventId, Long memberId) {
        if (eventMapper.findById(eventId) == null) {
            throw new SellerException(HttpStatus.NOT_FOUND, "행사를 찾을 수 없어요.");
        }
        return mapper.findByEvent(eventId, memberId, Policy.EVENT_PRODUCT_LIST_LIMIT);
    }

    /**
     * 외부 주소를 돌려준다. 보이지 않는 상품이면 404.
     * 클릭 수는 같은 IP·같은 상품이면 일정 시간에 한 번만 올린다 (주소는 그때도 돌려준다).
     */
    @Transactional
    public String click(long linkId, String clientIp) {
        String url = mapper.findVisibleExternalUrl(linkId);
        if (url == null || !LinkRules.isHttpUrl(url)) {
            throw new SellerException(HttpStatus.NOT_FOUND, "판매가 끝났거나 찾을 수 없는 상품이에요.");
        }
        if (clickThrottle.shouldCount(linkId, clientIp)) {
            mapper.increaseClickCount(linkId);
            mapper.upsertDailyClick(linkId, LocalDate.now(Policy.ZONE));
        }
        return url;
    }

    @Transactional(readOnly = true)
    public PageResponse<PublicProduct> wishes(long memberId, PageRequest page) {
        return new PageResponse<>(mapper.findWishes(memberId, page), mapper.countWishes(memberId), page);
    }

    /** 이미 찜했으면 그대로 둔다 */
    @Transactional
    public void wish(long memberId, long linkId) {
        if (mapper.findVisibleExternalUrl(linkId) == null) {
            throw new SellerException(HttpStatus.NOT_FOUND, "판매가 끝났거나 찾을 수 없는 상품이에요.");
        }
        int inserted;
        try {
            inserted = mapper.insertWish(memberId, linkId);
        } catch (DuplicateKeyException e) {
            inserted = 0;
        }
        if (inserted == 1) mapper.increaseWishCount(linkId);
    }

    @Transactional
    public void unwish(long memberId, long linkId) {
        if (mapper.deleteWish(memberId, linkId) == 1) mapper.decreaseWishCount(linkId);
    }
}
