package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.funding.domain.FundingCodes;
import com.popcon.funding.dto.FundingDtos.BackerRow;
import com.popcon.funding.dto.FundingDtos.FundingEditView;
import com.popcon.funding.dto.FundingDtos.FundingForm;
import com.popcon.funding.dto.FundingDtos.PartnerFundingRow;
import com.popcon.funding.dto.FundingDtos.SavedFunding;
import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingMapper.EditRow;
import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.funding.mapper.FundingMapper.NewFunding;
import com.popcon.funding.mapper.FundingPledgeMapper;
import com.popcon.funding.mapper.FundingPostMapper;
import com.popcon.funding.service.FundingFormValidator.ValidFunding;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * [F] 관계자(행사 주최, ORGANIZER) 펀딩 관리: 등록(DRAFT) → 심사 요청(PENDING) → 관리자 승인(OPEN).
 * 소유자 검증은 여기서 한다 (AGENTS.md 7장). 남의 펀딩은 "없는 펀딩"처럼 404로 답한다.
 * 수정은 DRAFT·REJECTED에서만, version으로 동시 수정을 막는다 (AGENTS.md 4장 ③).
 */
@Service
public class FundingPartnerService {
    private final FundingMapper mapper;
    private final FundingPledgeMapper pledgeMapper;
    private final FundingPostMapper postMapper;
    private final FundingMemberGuard guard;
    private final FundingRefunder refunder;
    private final NotificationService notifications;
    private final Clock clock;

    @Autowired
    public FundingPartnerService(FundingMapper mapper, FundingPledgeMapper pledgeMapper, FundingPostMapper postMapper,
                                 FundingMemberGuard guard, FundingRefunder refunder,
                                 NotificationService notifications) {
        this(mapper, pledgeMapper, postMapper, guard, refunder, notifications, Clock.system(Policy.ZONE));
    }

    FundingPartnerService(FundingMapper mapper, FundingPledgeMapper pledgeMapper, FundingPostMapper postMapper,
                          FundingMemberGuard guard, FundingRefunder refunder, NotificationService notifications,
                          Clock clock) {
        this.mapper = mapper;
        this.pledgeMapper = pledgeMapper;
        this.postMapper = postMapper;
        this.guard = guard;
        this.refunder = refunder;
        this.notifications = notifications;
        this.clock = clock;
    }

    public PageResponse<PartnerFundingRow> list(long memberId, PageRequest page) {
        return new PageResponse<>(mapper.findByCreator(memberId, LocalDateTime.now(clock), page),
                mapper.countByCreator(memberId), page);
    }

    public FundingEditView detail(long memberId, long fundingId) {
        EditRow row = mapper.findEditRow(fundingId, LocalDateTime.now(clock));
        if (row == null || row.creatorMemberId() != memberId) throw FundingException.notFound();
        return toEditView(mapper, row);
    }

    @Transactional
    public SavedFunding create(long memberId, FundingForm form) {
        guard.requireOrganizer(memberId);
        ValidFunding valid = validate(form);
        NewFunding funding = new NewFunding(memberId, valid.typeCode(), valid.eventId(), valid.title(), valid.summary(),
                valid.description(), valid.imageUrl(), valid.goalAmount(), valid.startsAt(), valid.endsAt());
        mapper.insertFunding(funding);
        writeChildren(funding.fundingId, valid);
        return new SavedFunding(funding.fundingId, 0, FundingCodes.DRAFT);
    }

    /** ③ 낙관적 락. 0행이면 남의 펀딩·고칠 수 없는 상태·다른 곳에서 먼저 고친 것 중 무엇인지 골라 알려 준다 */
    @Transactional
    public SavedFunding update(long memberId, long fundingId, FundingForm form) {
        guard.requireOrganizer(memberId);
        ValidFunding valid = validate(form);
        if (form.version() == null) throw FundingException.badRequest("펀딩을 다시 불러온 뒤 저장해 주세요.");
        int updated = mapper.updateFunding(fundingId, memberId, form.version(), valid.typeCode(), valid.eventId(),
                valid.title(), valid.summary(), valid.description(), valid.imageUrl(), valid.goalAmount(),
                valid.startsAt(), valid.endsAt());
        if (updated == 0) throw explainNoUpdate(memberId, fundingId);
        // 모집 전이라 후원이 없다. 리워드·버스·광고를 통째로 바꾼다
        mapper.deleteRewards(fundingId);
        mapper.deleteBuses(fundingId);
        mapper.deleteAd(fundingId);
        writeChildren(fundingId, valid);
        FundingRow saved = mapper.findById(fundingId);
        return new SavedFunding(fundingId, saved.version(), saved.status());
    }

    @Transactional
    public SavedFunding submit(long memberId, long fundingId, Integer version) {
        guard.requireOrganizer(memberId);
        FundingRow row = owned(memberId, fundingId);
        if (version == null) throw FundingException.badRequest("펀딩을 다시 불러온 뒤 심사를 요청해 주세요.");
        if (mapper.countRewards(fundingId) == 0) throw FundingException.badRequest("리워드를 하나 이상 등록해 주세요.");
        if (FundingCodes.TYPE_BUS.equals(row.typeCode()) && mapper.countBuses(fundingId) == 0) {
            throw FundingException.badRequest("탑승할 버스를 하나 이상 등록해 주세요.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!row.endsAt().isAfter(now)) throw FundingException.badRequest("모집 종료 시각이 지났어요. 기간을 고친 뒤 요청해 주세요.");
        if (mapper.submit(fundingId, memberId, version, now) == 0) throw explainNoUpdate(memberId, fundingId);
        FundingRow saved = mapper.findById(fundingId);
        return new SavedFunding(fundingId, saved.version(), saved.status());
    }

    /**
     * 관계자 취소. 모집 중이면 결제 확정 후원을 모두 환불한다. 마감 뒤(정산 대기)에는 정산에 맡긴다.
     * 잠금 순서: funding → funding_pledge (정산·결제 확정과 같다)
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SavedFunding cancel(long memberId, long fundingId) {
        guard.requireOrganizer(memberId);
        FundingRow row = mapper.lockById(fundingId);
        if (row == null || row.creatorMemberId() != memberId) throw FundingException.notFound();
        LocalDateTime now = LocalDateTime.now(clock);
        if (!FundingCodes.CANCELLABLE.contains(row.status())) throw FundingException.conflict("이미 끝난 펀딩이에요.");
        boolean open = FundingCodes.OPEN.equals(row.status());
        if (open && !row.endsAt().isAfter(now)) {
            throw FundingException.conflict("마감된 펀딩은 정산 중이라 취소할 수 없어요.");
        }
        mapper.markCancelled(fundingId);
        if (open) {
            mapper.cancelOpenBuses(fundingId);
            refunder.refundAll(row, now, "후원한 펀딩이 취소됐어요",
                    "'" + row.title() + "' 펀딩을 개설자가 취소했어요.");
        }
        FundingRow saved = mapper.findById(fundingId);
        return new SavedFunding(fundingId, saved.version(), saved.status());
    }

    /** 개설자 소식(NOTICE). 결제 확정 후원자에게 알린다 */
    @Transactional
    public void postNotice(long memberId, long fundingId, String content) {
        guard.requireOrganizer(memberId);
        FundingRow row = owned(memberId, fundingId);
        if (!FundingCodes.PUBLIC_DETAIL.contains(row.status())) {
            throw FundingException.conflict("공개된 펀딩에만 소식을 올릴 수 있어요.");
        }
        // 취소된 펀딩은 후원금이 모두 환불돼 받을 후원자가 없다
        if (FundingCodes.CANCELLED.equals(row.status())) {
            throw FundingException.conflict("취소된 펀딩에는 소식을 올릴 수 없어요.");
        }
        String text = FundingPostService.content(content);
        postMapper.insert(fundingId, memberId, FundingCodes.POST_NOTICE, text);
        String preview = text.length() > 80 ? text.substring(0, 80) + "…" : text;
        // 후원자 수만큼 알림이 나가므로 한 묶음으로 저장한다 (커밋 뒤 한 트랜잭션, 여러 행 INSERT)
        notifications.notifyAllAfterCommit(pledgeMapper.findPledgedMemberIds(fundingId).stream()
                .map(backerId -> new NotificationService.Notice(backerId, NotificationType.FUNDING,
                        "'" + row.title() + "' 새 소식", preview, FundingLinks.detail(fundingId)))
                .toList());
    }

    public PageResponse<BackerRow> backers(long memberId, long fundingId, PageRequest page) {
        owned(memberId, fundingId);
        return new PageResponse<>(pledgeMapper.findBackers(fundingId, page), pledgeMapper.countBackers(fundingId), page);
    }

    private FundingRow owned(long memberId, long fundingId) {
        FundingRow row = mapper.findById(fundingId);
        if (row == null || row.creatorMemberId() != memberId) throw FundingException.notFound();
        return row;
    }

    private ValidFunding validate(FundingForm form) {
        // 유형을 먼저 확인한다: 모르는 유형이면 유형별 검사(버스·광고) 안내보다 이 안내가 맞다
        String typeCode = form == null ? null : FundingFormValidator.trim(form.typeCode());
        if (typeCode != null && mapper.countActiveType(typeCode) == 0) {
            throw FundingException.badRequest("열 수 없는 펀딩 유형이에요.");
        }
        ValidFunding valid = FundingFormValidator.validate(form, LocalDateTime.now(clock));
        if (valid.eventId() != null && mapper.findVisibleEventTitle(valid.eventId()) == null) {
            throw FundingException.badRequest("연결할 행사를 찾을 수 없어요.");
        }
        return valid;
    }

    private void writeChildren(long fundingId, ValidFunding valid) {
        mapper.insertRewards(fundingId, valid.rewards());
        if (!valid.buses().isEmpty()) mapper.insertBuses(fundingId, valid.buses());
        if (valid.ad() != null) mapper.insertAd(fundingId, valid.ad());
    }

    private FundingException explainNoUpdate(long memberId, long fundingId) {
        FundingRow row = owned(memberId, fundingId);
        if (!FundingCodes.EDITABLE.contains(row.status())) {
            return FundingException.conflict("심사 중이거나 공개된 펀딩은 고칠 수 없어요. 소식으로 알려 주세요.");
        }
        return FundingException.conflict("다른 곳에서 먼저 수정했어요. 다시 불러온 뒤 저장해 주세요.");
    }

    static FundingEditView toEditView(FundingMapper mapper, EditRow row) {
        long id = row.fundingId();
        return new FundingEditView(id, row.typeCode(), row.eventId(), row.eventTitle(), row.title(), row.summary(),
                row.description(), row.imageUrl(), row.goalAmount(), row.pledgedAmount(), row.backerCount(),
                row.startsAt(), row.endsAt(), row.status(), row.phase(), row.rejectReason(), row.version(),
                row.creatorNickname(), mapper.findRewards(id), mapper.findBuses(id), mapper.findAd(id));
    }
}
