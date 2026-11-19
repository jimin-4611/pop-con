package com.popcon.ticketing.service;

import com.popcon.ticketing.domain.*;
import com.popcon.ticketing.dto.TicketingRegistrationRequest;
import com.popcon.ticketing.repository.TicketingRegistrationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** [P/T] 행사당 한 번의 지정석 티켓팅을 승인 대기로 등록한다. */
@Service
public class TicketingRegistrationService {
    private final TicketingRegistrationRepository repository;

    public TicketingRegistrationService(TicketingRegistrationRepository repository) {
        this.repository = repository;
    }

    public record RegistrationResult(long eventId, long ticketingId) {}

    public static class OrganizerRequired extends RuntimeException {}

    @Transactional
    public RegistrationResult register(long memberId, TicketingRegistrationRequest request) {
        if (!repository.isActiveOrganizer(memberId)) {
            throw new OrganizerRequired();
        }
        String poster = validate(request);
        String title = request.title().trim();
        String normalized = title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        if (normalized.isEmpty() || normalized.length() > 200) {
            throw new IllegalArgumentException("행사명에 글자나 숫자를 입력해 주세요.");
        }

        var venue = new RegistrationVenue(request.venue().trim(), request.address().trim(), memberId);
        var layout = new RegistrationLayout(memberId, request.venue().trim(), request.columns(), request.rows());
        repository.save(venue);
        repository.save(layout);
        for (var seat : request.seats()) {
            repository.save(new RegistrationSeat(layout.id(), seat.name().trim(), seat.x(), seat.y(), seat.price()));
        }
        for (var facility : request.facilities()) {
            repository.save(new RegistrationObject(layout.id(), facility.type(), facility.name().trim(),
                    facility.x(), facility.y(), facility.width(), facility.height()));
        }

        var prices = request.seats().stream().mapToInt(TicketingRegistrationRequest.Seat::price).summaryStatistics();
        var event = new RegistrationEvent(title, normalized, request.category().name(), request.description().trim(),
                poster, request.startDate(), request.endDate(), prices.getMin(), prices.getMax(),
                venue.id(), memberId, layout.id(), request.maxPerMember());
        repository.save(event);
        var ticketing = new Ticketing(event.id(), layout.id(), request.bookingOpensAt(),
                request.bookingClosesAt(), request.maxPerMember());
        repository.save(ticketing);
        return new RegistrationResult(event.id(), ticketing.id());
    }

    private String validate(TicketingRegistrationRequest request) {
        if (request.endDate().isBefore(request.startDate())) {
            throw new IllegalArgumentException("행사 종료일은 시작일보다 빠를 수 없어요.");
        }
        if (!request.bookingOpensAt().isBefore(request.bookingClosesAt())) {
            throw new IllegalArgumentException("티켓 판매 종료는 오픈보다 늦어야 해요.");
        }
        boolean[][] occupied = new boolean[request.rows()][request.columns()];
        Set<String> names = new HashSet<>();
        for (var seat : request.seats()) {
            if (!names.add(seat.name().trim().toUpperCase(Locale.ROOT))) {
                throw new IllegalArgumentException("좌석 이름은 배치도 안에서 중복될 수 없어요.");
            }
            occupy(occupied, seat.x(), seat.y(), 1, 1);
        }
        for (var facility : request.facilities()) {
            occupy(occupied, facility.x(), facility.y(), facility.width(), facility.height());
        }
        String poster = request.posterUrl();
        if (poster == null || poster.isBlank()) {
            return null;
        }
        poster = poster.trim();
        URI uri;
        try {
            uri = URI.create(poster);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("올바른 포스터 이미지 주소를 입력해 주세요.");
        }
        if (uri.getHost() == null || !("https".equalsIgnoreCase(uri.getScheme())
                || "http".equalsIgnoreCase(uri.getScheme()))) {
            throw new IllegalArgumentException("포스터는 http 또는 https 주소를 입력해 주세요.");
        }
        return poster;
    }

    private void occupy(boolean[][] occupied, int x, int y, int width, int height) {
        int right = x + width - 1;
        int bottom = y + height - 1;
        if (right > occupied[0].length || bottom > occupied.length) {
            throw new IllegalArgumentException("배치도 밖에 놓인 좌석 또는 시설물이 있어요.");
        }
        for (int row = y - 1; row < bottom; row++) {
            for (int col = x - 1; col < right; col++) {
                if (occupied[row][col]) {
                    throw new IllegalArgumentException("좌석 또는 시설물 위치가 겹쳐요.");
                }
                occupied[row][col] = true;
            }
        }
    }
}
