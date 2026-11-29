package com.popcon.funding.service;

import com.popcon.funding.domain.FundingCodes;
import com.popcon.funding.mapper.FundingPostMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** [F] 응원 댓글(COMMENT) 쓰기·지우기. 개설자 소식(NOTICE)은 FundingPartnerService.postNotice */
@Service
public class FundingPostService {
    private final FundingPostMapper postMapper;
    private final FundingQueryService queryService;
    private final FundingMemberGuard guard;

    public FundingPostService(FundingPostMapper postMapper, FundingQueryService queryService, FundingMemberGuard guard) {
        this.postMapper = postMapper;
        this.queryService = queryService;
        this.guard = guard;
    }

    @Transactional
    public void comment(long memberId, long fundingId, String content) {
        guard.requireActive(memberId);
        queryService.requirePublic(fundingId);
        postMapper.insert(fundingId, memberId, FundingCodes.POST_COMMENT, content(content));
    }

    /** 작성자 본인 글만 지운다. TODO(확인 필요): 개설자·관리자의 댓글 숨김(HIDDEN)은 신고(report) 처리와 함께 정한다 */
    @Transactional
    public void deleteOwn(long memberId, long postId) {
        if (postMapper.deleteOwn(postId, memberId) == 0) {
            throw new FundingException(HttpStatus.NOT_FOUND, "글을 찾을 수 없어요.");
        }
    }

    static String content(String content) {
        String text = FundingFormValidator.trim(content);
        if (text == null) throw FundingException.badRequest("내용을 입력해 주세요.");
        if (text.length() > FundingCodes.POST_MAX_LENGTH) {
            throw FundingException.badRequest("글은 " + FundingCodes.POST_MAX_LENGTH + "자까지 쓸 수 있어요.");
        }
        return text;
    }
}
