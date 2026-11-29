package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.funding.domain.FundingCodes;
import com.popcon.funding.dto.FundingDtos.AdForm;
import com.popcon.funding.dto.FundingDtos.BusForm;
import com.popcon.funding.dto.FundingDtos.FundingForm;
import com.popcon.funding.dto.FundingDtos.RewardForm;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * [F] 펀딩 등록·수정 입력 검사 (DB 없이 끝나는 것만). 통과하면 앞뒤 공백을 지운 값으로 돌려준다.
 * 코드표(funding_type)·연결 행사 확인은 DB가 필요해서 FundingPartnerService가 한다.
 */
final class FundingFormValidator {

    static final int TITLE_MAX = 100;
    static final int SUMMARY_MAX = 300;
    /** funding.description은 MEDIUMTEXT지만 화면 입력은 이 정도로 막는다. TODO(확인 필요): 설계서 값 */
    static final int DESCRIPTION_MAX = 20_000;
    static final int URL_MAX = 500;
    static final int REWARD_NAME_MAX = 100;
    static final int REWARD_DESCRIPTION_MAX = 500;
    static final int MAX_REWARD_QTY = 100_000;
    static final int ROUTE_MAX = 100;
    static final int PLACE_MAX = 200;
    static final int MAX_BUS_SEATS = 100;
    /** 1인 최대 수량을 비워 두면 funding_reward.max_per_member 기본값 */
    static final int DEFAULT_MAX_PER_MEMBER = 4;

    private static final Pattern HTTP_URL = Pattern.compile("^https?://[^\\s<>\"']+$");

    private FundingFormValidator() {
    }

    record ValidFunding(String typeCode, Long eventId, String title, String summary, String description,
                        String imageUrl, int goalAmount, LocalDateTime startsAt, LocalDateTime endsAt,
                        List<RewardForm> rewards, List<BusForm> buses, AdForm ad) {}

    static ValidFunding validate(FundingForm form, LocalDateTime now) {
        if (form == null) throw FundingException.badRequest("펀딩 정보를 입력해 주세요.");
        String typeCode = trim(form.typeCode());
        if (typeCode == null) throw FundingException.badRequest("펀딩 유형을 골라 주세요.");
        String title = required(form.title(), TITLE_MAX, "펀딩 제목");
        String summary = optional(form.summary(), SUMMARY_MAX, "한 줄 소개");
        String description = optional(form.description(), DESCRIPTION_MAX, "상세 소개");
        String imageUrl = url(form.imageUrl(), "대표 이미지 주소");

        Integer goal = form.goalAmount();
        if (goal == null || goal < 1 || goal > Policy.FUNDING_MAX_GOAL_AMOUNT) {
            throw FundingException.badRequest("목표 금액은 1원부터 "
                    + FundingLinks.won(Policy.FUNDING_MAX_GOAL_AMOUNT) + "까지 입력할 수 있어요.");
        }
        LocalDateTime startsAt = form.startsAt();
        LocalDateTime endsAt = form.endsAt();
        if (startsAt == null || endsAt == null) throw FundingException.badRequest("모집 기간을 입력해 주세요.");
        if (!startsAt.isBefore(endsAt)) throw FundingException.badRequest("모집 종료는 시작보다 늦어야 해요.");
        if (!endsAt.isAfter(now)) throw FundingException.badRequest("모집 종료 시각이 이미 지났어요.");
        if (startsAt.plusDays(Policy.FUNDING_MAX_PERIOD_DAYS).isBefore(endsAt)) {
            throw FundingException.badRequest("모집 기간은 최대 " + Policy.FUNDING_MAX_PERIOD_DAYS + "일이에요.");
        }

        List<RewardForm> rewards = rewards(form.rewards());
        boolean bus = FundingCodes.TYPE_BUS.equals(typeCode);
        List<BusForm> buses = form.buses() == null ? List.of() : form.buses();
        if (bus) {
            buses = buses(buses, endsAt);
        } else if (!buses.isEmpty()) {
            throw FundingException.badRequest("팬 버스 펀딩에서만 버스를 등록할 수 있어요.");
        }
        AdForm ad = FundingCodes.TYPE_AD.equals(typeCode) ? ad(form.ad()) : null;
        return new ValidFunding(typeCode, form.eventId(), title, summary, description, imageUrl, goal,
                startsAt, endsAt, rewards, buses, ad);
    }

    private static List<RewardForm> rewards(List<RewardForm> input) {
        if (input == null || input.isEmpty()) throw FundingException.badRequest("리워드를 하나 이상 등록해 주세요.");
        if (input.size() > Policy.FUNDING_MAX_REWARDS) {
            throw FundingException.badRequest("리워드는 " + Policy.FUNDING_MAX_REWARDS + "개까지 등록할 수 있어요.");
        }
        List<RewardForm> result = new ArrayList<>();
        for (RewardForm reward : input) {
            if (reward == null) throw FundingException.badRequest("리워드 정보를 입력해 주세요.");
            String name = required(reward.name(), REWARD_NAME_MAX, "리워드 이름");
            String description = optional(reward.description(), REWARD_DESCRIPTION_MAX, "리워드 설명");
            Integer price = reward.price();
            if (price == null || price < 1 || price > Policy.FUNDING_MAX_REWARD_PRICE) {
                throw FundingException.badRequest("리워드 금액은 1원부터 "
                        + FundingLinks.won(Policy.FUNDING_MAX_REWARD_PRICE) + "까지예요.");
            }
            Integer total = reward.totalQty();
            if (total == null || total < 1 || total > MAX_REWARD_QTY) {
                throw FundingException.badRequest("리워드 수량은 1개부터 " + MAX_REWARD_QTY + "개까지예요.");
            }
            int maxPerMember = reward.maxPerMember() == null ? DEFAULT_MAX_PER_MEMBER : reward.maxPerMember();
            if (maxPerMember < 1 || maxPerMember > Policy.FUNDING_MAX_PER_MEMBER_LIMIT) {
                throw FundingException.badRequest("1인 최대 수량은 1개부터 "
                        + Policy.FUNDING_MAX_PER_MEMBER_LIMIT + "개까지예요.");
            }
            result.add(new RewardForm(name, description, price, total, Math.min(maxPerMember, total)));
        }
        return result;
    }

    /** TODO(확인 필요): 버스는 모집이 끝난 뒤에 출발한다고 가정했다 (출발 전 운행 확정·취소를 정해야 해서) */
    private static List<BusForm> buses(List<BusForm> input, LocalDateTime endsAt) {
        if (input.isEmpty()) throw FundingException.badRequest("탑승할 버스를 하나 이상 등록해 주세요.");
        if (input.size() > Policy.FUNDING_MAX_BUSES) {
            throw FundingException.badRequest("버스는 " + Policy.FUNDING_MAX_BUSES + "대까지 등록할 수 있어요.");
        }
        List<BusForm> result = new ArrayList<>();
        for (BusForm bus : input) {
            if (bus == null) throw FundingException.badRequest("버스 정보를 입력해 주세요.");
            String route = required(bus.routeName(), ROUTE_MAX, "노선 이름");
            String place = required(bus.departurePlace(), PLACE_MAX, "출발 장소");
            if (bus.departureAt() == null) throw FundingException.badRequest("버스 출발 시각을 입력해 주세요.");
            if (!bus.departureAt().isAfter(endsAt)) {
                throw FundingException.badRequest("버스 출발은 모집이 끝난 뒤여야 해요.");
            }
            if (bus.returnAt() != null && !bus.returnAt().isAfter(bus.departureAt())) {
                throw FundingException.badRequest("복귀 출발은 출발 시각보다 늦어야 해요.");
            }
            Integer seats = bus.totalSeats();
            if (seats == null || seats < 1 || seats > MAX_BUS_SEATS) {
                throw FundingException.badRequest("버스 좌석은 1석부터 " + MAX_BUS_SEATS + "석까지예요.");
            }
            int min = bus.minPassengers() == null ? 1 : bus.minPassengers();
            if (min < 1 || min > seats) throw FundingException.badRequest("운행 최소 인원은 1명부터 좌석 수까지예요.");
            result.add(new BusForm(route, place, bus.departureAt(), bus.returnAt(), seats, min));
        }
        return result;
    }

    private static AdForm ad(AdForm ad) {
        if (ad == null) throw FundingException.badRequest("광고 게재 정보를 입력해 주세요.");
        String place = required(ad.adPlace(), PLACE_MAX, "광고 장소");
        if (ad.adStartsOn() == null || ad.adEndsOn() == null) {
            throw FundingException.badRequest("광고 게재 기간을 입력해 주세요.");
        }
        if (ad.adEndsOn().isBefore(ad.adStartsOn())) {
            throw FundingException.badRequest("광고 게재 종료일은 시작일보다 빠를 수 없어요.");
        }
        return new AdForm(place, ad.adStartsOn(), ad.adEndsOn(), url(ad.designUrl(), "시안 이미지 주소"));
    }

    static String trim(String value) {
        if (value == null) return null;
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String required(String value, int max, String label) {
        String trimmed = trim(value);
        if (trimmed == null) throw FundingException.badRequest(label + "을(를) 입력해 주세요.");
        if (trimmed.length() > max) throw FundingException.badRequest(label + "은(는) " + max + "자까지 쓸 수 있어요.");
        return trimmed;
    }

    private static String optional(String value, int max, String label) {
        String trimmed = trim(value);
        if (trimmed != null && trimmed.length() > max) {
            throw FundingException.badRequest(label + "은(는) " + max + "자까지 쓸 수 있어요.");
        }
        return trimmed;
    }

    /** 외부 이미지 주소는 http(s)만 받는다 (javascript: 등 차단) */
    private static String url(String value, String label) {
        String trimmed = trim(value);
        if (trimmed == null) return null;
        if (trimmed.length() > URL_MAX || !HTTP_URL.matcher(trimmed).matches()) {
            throw FundingException.badRequest(label + "는 http:// 또는 https://로 시작해야 해요.");
        }
        return trimmed;
    }
}
