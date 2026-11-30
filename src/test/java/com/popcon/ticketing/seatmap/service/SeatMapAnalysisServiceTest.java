package com.popcon.ticketing.seatmap.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.repository.TicketingRegistrationRepository;
import com.popcon.ticketing.seatmap.ai.SeatMapAnalyzer;
import com.popcon.ticketing.seatmap.ai.SeatMapReading;
import com.popcon.ticketing.seatmap.repository.SeatMapAiRateRepository;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException.Reason;
import com.popcon.upload.domain.ImageType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-02] AI 사진 분석 규칙: 주최사만, 꺼져 있으면 503, 사진 형식은 파일 내용으로, 시간당 횟수 제한 */
class SeatMapAnalysisServiceTest {
    private static final long MEMBER = 5L;
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16};
    static final byte[] WEBP = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);

    private TicketingRegistrationRepository organizers;
    private SeatMapAiRateRepository rate;
    private SeatMapAnalyzer analyzer;
    private SeatMapAnalysisService service;

    @BeforeEach
    void setUp() {
        organizers = mock(TicketingRegistrationRepository.class);
        rate = mock(SeatMapAiRateRepository.class);
        analyzer = mock(SeatMapAnalyzer.class);
        service = new SeatMapAnalysisService(organizers, rate, analyzer);
        when(organizers.isActiveOrganizer(MEMBER)).thenReturn(true);
        when(analyzer.isEnabled()).thenReturn(true);
        when(rate.tryAcquire(eq(MEMBER), anyLong())).thenReturn(true);
    }

    private static MockMultipartFile image(String contentType, byte[] bytes) {
        return new MockMultipartFile("image", "map", contentType, bytes);
    }

    private static SeatMapReading oneSection() {
        return new SeatMapReading(true, "읽었어요.", null, List.of(),
                List.of(new SeatMapReading.Section("SEATS", "", "A구역", "R석", 2, List.of(10, 12), List.of(5, 3),
                        "4", "TOP", "RTL", 0.1, 0.1, 0.4, 0.3, 0)),
                List.of());
    }

    private void assertRejected(Long memberId, MockMultipartFile file, Reason reason) {
        assertThatThrownBy(() -> service.analyze(memberId, file))
                .isInstanceOfSatisfying(SeatMapAnalysisException.class, e -> assertThat(e.reason()).isEqualTo(reason));
    }

    @Test
    void 주최사가_아니면_403이고_분석하지_않는다() {
        when(organizers.isActiveOrganizer(MEMBER)).thenReturn(false);

        assertRejected(MEMBER, image("image/png", PNG), Reason.NOT_ORGANIZER);
        assertRejected(null, image("image/png", PNG), Reason.NOT_ORGANIZER);
        verify(analyzer, never()).analyze(any(), any());
        verify(rate, never()).tryAcquire(anyLong(), anyLong());
    }

    @Test
    void API_키가_없으면_503() {
        when(analyzer.isEnabled()).thenReturn(false);

        assertRejected(MEMBER, image("image/png", PNG), Reason.DISABLED);
        assertThat(service.isEnabled()).isFalse();
    }

    @Test
    void 헤더가_이미지여도_내용이_사진이_아니면_400() {
        assertRejected(MEMBER, image("image/png", "<svg onload=alert(1)>".getBytes(StandardCharsets.UTF_8)),
                Reason.INVALID_IMAGE);
        assertRejected(MEMBER, image("image/jpeg", new byte[0]), Reason.INVALID_IMAGE);
        assertRejected(MEMBER, image("image/gif", "GIF89a....".getBytes(StandardCharsets.US_ASCII)), Reason.INVALID_IMAGE);
        verify(rate, never()).tryAcquire(anyLong(), anyLong());
        verify(analyzer, never()).analyze(any(), any());
    }

    @Test
    void 사진_형식은_헤더가_아니라_파일_내용으로_정한다() {
        when(analyzer.analyze(any(), any())).thenReturn(Optional.of(oneSection()));

        service.analyze(MEMBER, image("application/octet-stream", JPEG));
        service.analyze(MEMBER, image("image/jpeg", PNG));
        service.analyze(MEMBER, image("image/png", WEBP));

        verify(analyzer).analyze(JPEG, ImageType.JPEG);
        verify(analyzer).analyze(PNG, ImageType.PNG);
        verify(analyzer).analyze(WEBP, ImageType.WEBP);
    }

    @Test
    void 크기_한도를_넘으면_413() {
        byte[] big = Arrays.copyOf(PNG, Policy.SEAT_MAP_AI_MAX_IMAGE_BYTES + 1);

        assertRejected(MEMBER, image("image/png", big), Reason.TOO_LARGE);
    }

    @Test
    void 시간당_횟수를_넘으면_429이고_Claude를_부르지_않는다() {
        when(rate.tryAcquire(eq(MEMBER), anyLong())).thenReturn(false);

        assertRejected(MEMBER, image("image/png", PNG), Reason.RATE_LIMITED);
        verify(analyzer, never()).analyze(any(), any());
    }

    @Test
    void Claude_호출이_실패하면_502() {
        when(analyzer.analyze(any(), any())).thenReturn(Optional.empty());

        assertRejected(MEMBER, image("image/png", PNG), Reason.AI_FAILED);
    }

    @Test
    void 성공하면_정규화한_결과를_돌려준다() {
        when(analyzer.analyze(any(), any())).thenReturn(Optional.of(oneSection()));

        var result = service.analyze(MEMBER, image("image/png", PNG));

        assertThat(result.seatMap()).isTrue();
        assertThat(result.sections()).singleElement()
                .satisfies(s -> {
                    assertThat(s.rowSeats()).containsExactly(10, 12);
                    assertThat(s.seatStarts()).containsExactly(5, 3);
                    assertThat(s.firstRowLabel()).isEqualTo("4");
                });
        assertThat(result.grades()).extracting(g -> g.name()).containsExactly("R석");
    }
}
