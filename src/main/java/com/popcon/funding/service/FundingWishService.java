package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.funding.dto.FundingDtos.FundingCard;
import com.popcon.funding.mapper.FundingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * [F] 펀딩 찜. funding_wish(회원·펀딩당 1건)에 실제로 넣거나 지웠을 때만 wish_count를 조건부 UPDATE로 바꾼다
 * (두 번 눌러도 한 번만 센다).
 */
@Service
public class FundingWishService {
    private final FundingMapper mapper;
    private final FundingQueryService queryService;
    private final FundingMemberGuard guard;

    public FundingWishService(FundingMapper mapper, FundingQueryService queryService, FundingMemberGuard guard) {
        this.mapper = mapper;
        this.queryService = queryService;
        this.guard = guard;
    }

    @Transactional
    public boolean wish(long memberId, long fundingId) {
        guard.requireActive(memberId);
        queryService.requirePublic(fundingId);
        if (mapper.insertWish(memberId, fundingId) == 1) mapper.incrementWish(fundingId);
        return true;
    }

    @Transactional
    public boolean unwish(long memberId, long fundingId) {
        guard.requireActive(memberId);
        if (mapper.deleteWish(memberId, fundingId) == 1) mapper.decrementWish(fundingId);
        return false;
    }

    public PageResponse<FundingCard> myWishes(long memberId, PageRequest page) {
        return new PageResponse<>(mapper.findWishedPage(memberId, LocalDateTime.now(Policy.ZONE), page),
                mapper.countWished(memberId), page);
    }
}
