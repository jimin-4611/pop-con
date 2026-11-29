package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.funding.domain.FundingCodes;
import com.popcon.funding.dto.FundingDtos.FundingCard;
import com.popcon.funding.dto.FundingDtos.FundingDetail;
import com.popcon.funding.dto.FundingDtos.FundingTypeView;
import com.popcon.funding.dto.FundingDtos.PostView;
import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingPostMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** [F] 펀딩 공개 조회 (목록·상세·소식·댓글). 비회원도 본다 */
@Service
public class FundingQueryService {
    static final Set<String> STATES = Set.of("ALL", "ONGOING", "UPCOMING", "CLOSED");
    static final Set<String> SORTS = Set.of("ENDING", "LATEST", "POPULAR");

    private final FundingMapper mapper;
    private final FundingPostMapper postMapper;

    public FundingQueryService(FundingMapper mapper, FundingPostMapper postMapper) {
        this.mapper = mapper;
        this.postMapper = postMapper;
    }

    public List<FundingTypeView> types() {
        return mapper.findActiveTypes();
    }

    /** 허용 목록 밖의 state·sort는 기본값으로 바꾼다 (SQL에는 #{}·choose로만 들어간다) */
    public PageResponse<FundingCard> list(String typeCode, Long eventId, String state, String sort, PageRequest page) {
        String safeState = state != null && STATES.contains(state) ? state : "ALL";
        String safeSort = sort != null && SORTS.contains(sort) ? sort : "ENDING";
        String safeType = FundingFormValidator.trim(typeCode);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        List<FundingCard> content = mapper.findPublicPage(safeType, eventId, safeState, safeSort, now, page);
        long total = mapper.countPublic(safeType, eventId, safeState, now);
        return new PageResponse<>(content, total, page);
    }

    /** 공개 상태(OPEN·SUCCEEDED·FAILED·CANCELLED)만. 개설자 본인은 심사 전 펀딩도 미리 본다 */
    public FundingDetail detail(long fundingId, Long memberId) {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        FundingMapper.FundingRow row = mapper.findById(fundingId);
        if (row == null) throw FundingException.notFound();
        boolean mine = memberId != null && memberId == row.creatorMemberId();
        if (!FundingCodes.PUBLIC_DETAIL.contains(row.status()) && !mine) throw FundingException.notFound();
        FundingCard card = mapper.findCard(fundingId, now);
        boolean wished = memberId != null && mapper.countWish(memberId, fundingId) > 0;
        return new FundingDetail(card, mapper.findDescription(fundingId), mapper.findRewards(fundingId),
                mapper.findBuses(fundingId), mapper.findAd(fundingId), wished, mine, now);
    }

    public PageResponse<PostView> posts(long fundingId, String postType, Long memberId, PageRequest page) {
        String type = FundingCodes.POST_NOTICE.equals(postType) ? FundingCodes.POST_NOTICE : FundingCodes.POST_COMMENT;
        requirePublic(fundingId);
        return new PageResponse<>(postMapper.findVisible(fundingId, type, memberId, page),
                postMapper.countVisible(fundingId, type), page);
    }

    void requirePublic(long fundingId) {
        FundingMapper.FundingRow row = mapper.findById(fundingId);
        if (row == null || !FundingCodes.PUBLIC_DETAIL.contains(row.status())) throw FundingException.notFound();
    }
}
