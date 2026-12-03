package com.popcon.ticketing.seatmap.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.seatmap.ai.SeatMapReading;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.FacilityType;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.FrontEdge;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.Grade;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.Numbering;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.Section;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.SectionKind;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.Stage;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** [T-02] 모델이 읽은 배치도를 화면 편집기가 그대로 쓸 수 있는 범위로 맞춘다. 순수 함수, 외부 의존 없음. */
public final class SeatMapNormalizer {

    static final int MAX_SECTIONS = 60;
    static final int MAX_ROWS = 60;
    static final int MAX_SEATS_PER_ROW = 80;
    static final int MAX_SEAT_START = 999;
    static final int MAX_GRADES = 20;
    static final int MAX_FACILITIES = 100;
    static final int MAX_CAPACITY = 100_000;
    /** 기울기·굴곡 한도(도). 편집기와 같다 */
    static final int MAX_TILT = 180;
    static final int NOTE_MAX = 200;
    /** 상자의 가로·세로 최소 비율. 폭이 0인 상자는 편집기가 놓을 수 없다 */
    static final double MIN_BOX = 0.01;

    // 좌석 이름 "등급 층 구역 열 번"이 50자(layout_seat 이름 한도) 안에 들도록 각 부분 길이를 자른다
    static final int GRADE_MAX = 10;
    static final int FLOOR_MAX = 8;
    static final int SECTION_NAME_MAX = 16;
    static final int FACILITY_NAME_MAX = 20;

    static final String DEFAULT_GRADE = "일반석";
    static final String NOT_A_SEAT_MAP_NOTE = "좌석 배치도로 읽을 수 있는 내용이 없어요.";
    static final String TRIMMED_NOTE = "좌석이 " + Policy.SEAT_MAP_MAX_SEATS + "석을 넘어 큰 구역의 뒤쪽 열을 일부 뺐어요.";

    /** 열 이름 시작값: 숫자 1~999(앞자리 0 없음) 또는 대문자 1~2자. 편집기와 같은 규칙 */
    private static final Pattern NUMBER_ROW_LABEL = Pattern.compile("[1-9][0-9]{0,2}");
    private static final Pattern LETTER_ROW_LABEL = Pattern.compile("[A-Z]{1,2}");

    private static final Map<FacilityType, String> FACILITY_LABELS = Map.of(
            FacilityType.STAIRS, "계단",
            FacilityType.ENTRANCE, "입구",
            FacilityType.EXIT, "출구",
            FacilityType.CONSOLE, "콘솔",
            FacilityType.WALL, "벽",
            FacilityType.STAGE, "무대",
            FacilityType.PATH, "통로");

    private SeatMapNormalizer() {
    }

    public static SeatMapAnalysisResponse normalize(SeatMapReading raw) {
        if (raw == null || !raw.seatMap()) {
            return notASeatMap(raw == null ? null : raw.note());
        }
        List<Section> sections = new ArrayList<>();
        for (SeatMapReading.Section section : nonNull(raw.sections())) {
            if (sections.size() == MAX_SECTIONS) {
                break;
            }
            sections.add(section(section, sections.size() + 1));
        }
        if (sections.isEmpty()) {
            return notASeatMap(raw.note());
        }
        String note = text(raw.note(), NOTE_MAX, "");
        int total = sections.stream().mapToInt(Section::seatCount).sum();
        if (total > Policy.SEAT_MAP_MAX_SEATS) {
            sections = trimToSeatLimit(sections, Policy.SEAT_MAP_MAX_SEATS);
            note = note.isEmpty() ? TRIMMED_NOTE : note + " " + TRIMMED_NOTE;
        }
        List<SeatMapAnalysisResponse.Facility> facilities = nonNull(raw.facilities()).stream()
                .limit(MAX_FACILITIES)
                .map(SeatMapNormalizer::facility)
                .toList();
        return new SeatMapAnalysisResponse(true, note, stage(raw.stage()), grades(raw.grades(), sections),
                sections, facilities);
    }

    private static SeatMapAnalysisResponse notASeatMap(String note) {
        return new SeatMapAnalysisResponse(false, text(note, NOTE_MAX, NOT_A_SEAT_MAP_NOTE), Stage.NONE,
                List.of(), List.of(), List.of());
    }

    private static Section section(SeatMapReading.Section raw, int number) {
        SectionKind kind = "STANDING".equals(upper(raw.kind())) ? SectionKind.STANDING : SectionKind.SEATS;
        List<Integer> rowSeats = kind == SectionKind.STANDING ? List.of() : rowSeats(raw.rows(), raw.rowSeats());
        Box box = Box.of(raw.left(), raw.top(), raw.right(), raw.bottom());
        return new Section(kind,
                text(raw.floor(), FLOOR_MAX, ""),
                text(raw.name(), SECTION_NAME_MAX, "구역" + number),
                text(raw.gradeName(), GRADE_MAX, DEFAULT_GRADE),
                rowSeats.size(),
                rowSeats,
                seatStarts(rowSeats.size(), raw.seatStarts()),
                firstRowLabel(raw.firstRowLabel()),
                frontEdge(raw.frontEdge()),
                enumOr(Numbering.class, raw.numbering(), Numbering.LTR),
                box.left(), box.top(), box.right(), box.bottom(),
                kind == SectionKind.STANDING ? clamp(raw.capacity(), 0, MAX_CAPACITY) : 0,
                kind == SectionKind.STANDING ? 0 : tilt(raw.rotation()),
                kind == SectionKind.STANDING ? 0 : tilt(raw.curve()));
    }

    private static int tilt(int degrees) {
        return clamp(degrees, -MAX_TILT, MAX_TILT);
    }

    /**
     * 열 수는 모델이 적은 rows를 따르고(열 이름을 보고 센 값이라 더 믿을 만하다), rowSeats가 짧으면 마지막 열 값으로 채운다.
     * rows가 없으면 rowSeats 개수를 쓴다.
     */
    static List<Integer> rowSeats(int rows, List<Integer> raw) {
        // 빈 값도 열 하나다. 걸러 내면 뒤 열들이 앞으로 밀린다
        List<Integer> counted = (raw == null ? List.<Integer>of() : raw).stream()
                .limit(MAX_ROWS)
                .map(n -> clamp(n == null ? 1 : n, 1, MAX_SEATS_PER_ROW))
                .toList();
        int target = rows > 0 ? Math.min(rows, MAX_ROWS) : Math.max(counted.size(), 1);
        List<Integer> result = new ArrayList<>(counted.subList(0, Math.min(counted.size(), target)));
        int fill = result.isEmpty() ? 1 : result.get(result.size() - 1);
        while (result.size() < target) {
            result.add(fill);
        }
        return List.copyOf(result);
    }

    /** 열마다 첫 좌석 번호. 개수는 열 수에 맞추고, 모자라면 마지막 값(없으면 1)으로 채운다 */
    static List<Integer> seatStarts(int rows, List<Integer> raw) {
        List<Integer> result = new ArrayList<>(rows);
        for (Integer n : raw == null ? List.<Integer>of() : raw) {
            if (result.size() == rows) {
                break;
            }
            result.add(clamp(n == null ? 1 : n, 1, MAX_SEAT_START));
        }
        int fill = result.isEmpty() ? 1 : result.get(result.size() - 1);
        while (result.size() < rows) {
            result.add(fill);
        }
        return List.copyOf(result);
    }

    /** 그때그때 좌석이 가장 많은 구역의 맨 뒤 열(무대에서 먼 열)을 하나씩 뺀다. 구역마다 1열은 남긴다 */
    static List<Section> trimToSeatLimit(List<Section> sections, int maxSeats) {
        List<List<Integer>> rows = new ArrayList<>();
        int[] totals = new int[sections.size()];
        int total = 0;
        for (int i = 0; i < sections.size(); i++) {
            rows.add(new ArrayList<>(sections.get(i).rowSeats()));
            totals[i] = sections.get(i).seatCount();
            total += totals[i];
        }
        while (total > maxSeats) {
            int pick = -1;
            for (int i = 0; i < totals.length; i++) {
                if (rows.get(i).size() > 1 && (pick < 0 || totals[i] > totals[pick])) {
                    pick = i;
                }
            }
            if (pick < 0) {
                break;
            }
            List<Integer> picked = rows.get(pick);
            int removed = picked.remove(picked.size() - 1);
            totals[pick] -= removed;
            total -= removed;
        }
        List<Section> result = new ArrayList<>();
        for (int i = 0; i < sections.size(); i++) {
            Section s = sections.get(i);
            List<Integer> kept = List.copyOf(rows.get(i));
            List<Integer> starts = List.copyOf(s.seatStarts().subList(0, kept.size()));
            result.add(new Section(s.kind(), s.floor(), s.name(), s.gradeName(), kept.size(), kept, starts,
                    s.firstRowLabel(), s.frontEdge(), s.numbering(), s.left(), s.top(), s.right(), s.bottom(),
                    s.capacity(), s.rotation(), s.curve()));
        }
        return result;
    }

    /** 범례 등급에 구역이 쓰는 등급을 더한다. 편집기는 구역의 등급 이름으로 등급을 찾는다 */
    private static List<Grade> grades(List<SeatMapReading.Grade> raw, List<Section> sections) {
        Set<String> names = new LinkedHashSet<>();
        for (SeatMapReading.Grade grade : nonNull(raw)) {
            String name = text(grade.name(), GRADE_MAX, "");
            if (!name.isEmpty() && names.size() < MAX_GRADES) {
                names.add(name);
            }
        }
        for (Section section : sections) {
            names.add(section.gradeName());
        }
        return names.stream().map(Grade::new).toList();
    }

    private static Stage stage(SeatMapReading.Stage raw) {
        if (raw == null || !raw.found()) {
            return Stage.NONE;
        }
        Box box = Box.of(raw.left(), raw.top(), raw.right(), raw.bottom());
        return new Stage(true, box.left(), box.top(), box.right(), box.bottom(), tilt(raw.rotation()), tilt(raw.curve()));
    }

    private static SeatMapAnalysisResponse.Facility facility(SeatMapReading.Facility raw) {
        FacilityType type = enumOr(FacilityType.class, raw.type(), FacilityType.WALL);
        Box box = Box.of(raw.left(), raw.top(), raw.right(), raw.bottom());
        return new SeatMapAnalysisResponse.Facility(type, text(raw.name(), FACILITY_NAME_MAX, FACILITY_LABELS.get(type)),
                box.left(), box.top(), box.right(), box.bottom(), tilt(raw.rotation()), tilt(raw.curve()));
    }

    /** 적힌 열 이름 시작값("4", "C")을 그대로 쓴다. 규칙에 맞지 않으면 종류만 보고 "A" 또는 "1"로 돌린다 */
    static String firstRowLabel(String raw) {
        String value = upper(raw);
        if (value.endsWith("열")) {
            value = value.substring(0, value.length() - 1).trim();
        }
        if (NUMBER_ROW_LABEL.matcher(value).matches() || LETTER_ROW_LABEL.matcher(value).matches()) {
            return value;
        }
        return !value.isEmpty() && value.charAt(0) >= 'A' && value.charAt(0) <= 'Z' ? "A" : "1";
    }

    private static FrontEdge frontEdge(String raw) {
        return enumOr(FrontEdge.class, raw, FrontEdge.TOP);
    }

    /** 사진 비율 상자. 0~1로 자르고 모서리 순서를 바로잡고, 너무 얇으면 최소 크기로 넓힌다 */
    record Box(double left, double top, double right, double bottom) {
        static Box of(double x1, double y1, double x2, double y2) {
            double[] horizontal = span(ratio(x1), ratio(x2));
            double[] vertical = span(ratio(y1), ratio(y2));
            return new Box(horizontal[0], vertical[0], horizontal[1], vertical[1]);
        }

        private static double[] span(double a, double b) {
            double low = Math.min(a, b);
            double high = Math.max(a, b);
            if (high - low < MIN_BOX) {
                high = Math.min(1, low + MIN_BOX);
                low = high - MIN_BOX;
            }
            return new double[]{low, high};
        }

        private static double ratio(double value) {
            return Double.isFinite(value) ? Math.min(Math.max(value, 0), 1) : 0;
        }
    }

    private static <E extends Enum<E>> E enumOr(Class<E> type, String raw, E fallback) {
        String value = upper(raw);
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equals(value)) {
                return constant;
            }
        }
        return fallback;
    }

    private static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list.stream().filter(Objects::nonNull).toList();
    }

    private static String upper(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    private static int clamp(int value, int min, int max) {
        return Math.min(Math.max(value, min), max);
    }

    private static String text(String raw, int max, String fallback) {
        String trimmed = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (trimmed.isEmpty()) {
            return fallback;
        }
        return trimmed.length() > max ? trimmed.substring(0, max).trim() : trimmed;
    }
}
