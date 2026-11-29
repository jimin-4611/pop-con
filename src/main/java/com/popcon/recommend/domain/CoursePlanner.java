package com.popcon.recommend.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * [R-06] 코스 추천 순서 계산. 기준 장소에서 가장 가까운 곳부터, 그다음은 방금 들른 곳에서 가장 가까운 곳을
 * 차례로 고른다 (가까운 이웃 순서). 거리는 위도·경도 직선 거리(하버사인)다.
 * TODO(확인 필요): 실제 도보 경로 거리·운영 시간은 반영하지 않는다.
 */
public final class CoursePlanner {

    private static final double EARTH_RADIUS_METERS = 6_371_000;

    public record Point(double lat, double lng) {}

    /** 코스 한 곳: 앞 장소에서 온 거리(m) */
    public record Stop<T>(T item, int legMeters) {}

    public interface Located {
        Point point();
    }

    private CoursePlanner() {
    }

    public static <T extends Located> List<Stop<T>> order(Point start, List<T> spots, int maxStops) {
        List<T> left = new ArrayList<>(spots);
        List<Stop<T>> course = new ArrayList<>();
        Point here = start;
        while (!left.isEmpty() && course.size() < maxStops) {
            T nearest = null;
            double best = Double.MAX_VALUE;
            for (T spot : left) {
                double d = distanceMeters(here, spot.point());
                if (d < best) {
                    best = d;
                    nearest = spot;
                }
            }
            left.remove(nearest);
            course.add(new Stop<>(nearest, (int) Math.round(best)));
            here = nearest.point();
        }
        return course;
    }

    public static double distanceMeters(Point a, Point b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat()))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    /** 반경 안만 찾으려고 쓰는 위도·경도 상자 크기 (도) */
    public static double latDelta(int radiusMeters) {
        return Math.toDegrees(radiusMeters / EARTH_RADIUS_METERS);
    }

    public static double lngDelta(int radiusMeters, double lat) {
        double cos = Math.max(0.01, Math.cos(Math.toRadians(lat)));
        return Math.toDegrees(radiusMeters / (EARTH_RADIUS_METERS * cos));
    }
}
