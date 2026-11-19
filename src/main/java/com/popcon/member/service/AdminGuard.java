package com.popcon.member.service;

import com.popcon.member.domain.Member;
import com.popcon.member.mapper.MemberMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 관리자 조치 직전에 처리자 권한을 DB로 다시 확인한다 (AGENTS.md 7장). 세션의 권한은 로그인 시점 값이다 */
@Component
public class AdminGuard {

    /** member_suspension.reason, partner_request.reject_reason 이 VARCHAR(500) */
    static final int REASON_MAX_LENGTH = 500;

    private final MemberMapper memberMapper;

    public AdminGuard(MemberMapper memberMapper) {
        this.memberMapper = memberMapper;
    }

    public void requireActiveAdmin(Long adminId) {
        Member admin = adminId == null ? null : memberMapper.findById(adminId);
        if (admin == null || !"ROLE_ADMIN".equals(admin.getRole()) || !"ACTIVE".equals(admin.getStatus())) {
            throw new AdminActionException(HttpStatus.FORBIDDEN, "관리자 권한이 없습니다.");
        }
    }

    public static String requireReason(String reason) {
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new AdminActionException(HttpStatus.BAD_REQUEST, "사유를 입력해 주세요.");
        }
        if (trimmed.length() > REASON_MAX_LENGTH) {
            throw new AdminActionException(HttpStatus.BAD_REQUEST, "사유는 " + REASON_MAX_LENGTH + "자까지 쓸 수 있습니다.");
        }
        return trimmed;
    }
}
