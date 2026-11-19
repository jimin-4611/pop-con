package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.member.domain.PartnerRequest;
import com.popcon.member.dto.SignupForm.OrganizerApplication;
import com.popcon.member.mapper.PartnerRequestMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * [M-08] 관계자 전환 신청.
 * 신청만으로는 권한이 바뀌지 않는다. 회원은 관리자 승인(A-03) 전까지 ROLE_USER(일반 회원 기능만)다.
 * TODO(확인 필요): 승인·반려(A-03) API와 결과 알림(PARTNER_APPROVED / PARTNER_REJECTED)은 다음 작업.
 */
@Service
public class PartnerRequestService {

    private final PartnerRequestMapper partnerRequestMapper;

    public PartnerRequestService(PartnerRequestMapper partnerRequestMapper) {
        this.partnerRequestMapper = partnerRequestMapper;
    }

    /**
     * 행사 주최사 신청 (가입 트랜잭션 안에서 부른다).
     *
     * @throws AlreadyPendingException 이미 대기 중인 신청이 있으면
     */
    @Transactional
    public Long applyOrganizer(Long memberId, OrganizerApplication app) {
        PartnerRequest request = new PartnerRequest();
        request.setMemberId(memberId);
        request.setOrganization(app.getOrganization().trim());
        request.setManagerName(app.getManagerName().trim());
        request.setContactEmail(app.getContactEmail().trim().toLowerCase());
        request.setContact(app.getContact().trim());
        request.setPlannedEventName(blankToNull(app.getPlannedEventName()));
        request.setExpectedDailyVisitors(app.getExpectedDailyVisitors());
        request.setIntroduction(app.getIntroduction().trim());
        request.setBizNo(null); // 사업자등록번호 칸은 화면에서 비활성
        request.setPrivacyAgreedAt(LocalDateTime.now(Policy.ZONE).withNano(0));
        try {
            partnerRequestMapper.insert(request);
        } catch (DuplicateKeyException e) {
            throw new AlreadyPendingException();
        }
        partnerRequestMapper.insertType(request.getRequestId(), PartnerRequest.TYPE_ORGANIZER);
        return request.getRequestId();
    }

    /** 가장 최근 신청 (없으면 null) */
    public PartnerRequest findLatest(Long memberId) {
        return partnerRequestMapper.findLatestByMemberId(memberId);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public static class AlreadyPendingException extends RuntimeException {
        public AlreadyPendingException() {
            super("이미 심사 중인 관계자 신청이 있습니다.");
        }
    }
}
