package com.popcon.funding.service;

import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingMapper.MemberState;
import org.springframework.stereotype.Component;

/**
 * [F] 펀딩 기능을 쓸 수 있는 회원인지 DB로 다시 확인한다 (세션 값은 로그인 시점이다. AGENTS.md 7장).
 * 정지 계정의 쓰기 요청은 SuspendedMemberInterceptor가 먼저 막지만, 서비스에서도 한 번 더 본다.
 */
@Component
public class FundingMemberGuard {
    private final FundingMapper mapper;

    public FundingMemberGuard(FundingMapper mapper) {
        this.mapper = mapper;
    }

    /** 후원·찜·댓글: 정상(ACTIVE) 회원. 후원은 이메일 인증도 필요 (member.email_verified 주석: 예매·응모·펀딩 불가) */
    public MemberState requireActive(long memberId) {
        MemberState state = mapper.findMemberState(memberId);
        if (state == null || !"ACTIVE".equals(state.status())) {
            throw FundingException.forbidden("이용이 제한된 계정이에요.");
        }
        return state;
    }

    public MemberState requireVerified(long memberId) {
        MemberState state = requireActive(memberId);
        if (!state.emailVerified()) {
            throw FundingException.forbidden("이메일 인증을 마치면 후원할 수 있어요.");
        }
        return state;
    }

    /** 펀딩 개설·관리: 승인된 행사 주최(ORGANIZER) 관계자이고 이메일 인증을 마친 회원 */
    public void requireOrganizer(long memberId) {
        MemberState state = mapper.findMemberState(memberId);
        if (state == null || !"ACTIVE".equals(state.status()) || !"ROLE_PARTNER".equals(state.role())
                || !state.organizer()) {
            throw FundingException.forbidden("승인된 행사 주최 관계자만 펀딩을 열 수 있어요.");
        }
        if (!state.emailVerified()) {
            throw FundingException.forbidden("이메일 인증을 마치면 펀딩을 열 수 있어요.");
        }
    }
}
