package com.popcon.event.domain;

import java.time.LocalTime;

/** event_operating_hour 테이블 */
public class EventOperatingHour {

    private static final String[] DAY_LABELS = {"", "월", "화", "수", "목", "금", "토", "일"};

    private Long operatingHourId;
    private Long eventId;
    /** 1~7. TODO(확인 필요): 1=월요일(ISO) 기준으로 표시함. 설계서 기준이 다르면 DAY_LABELS를 바꾼다. */
    private int dayOfWeek;
    private LocalTime openTime;
    private LocalTime closeTime;

    public Long getOperatingHourId() { return operatingHourId; }
    public void setOperatingHourId(Long operatingHourId) { this.operatingHourId = operatingHourId; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public int getDayOfWeek() { return dayOfWeek; }
    public void setDayOfWeek(int dayOfWeek) { this.dayOfWeek = dayOfWeek; }
    public LocalTime getOpenTime() { return openTime; }
    public void setOpenTime(LocalTime openTime) { this.openTime = openTime; }
    public LocalTime getCloseTime() { return closeTime; }
    public void setCloseTime(LocalTime closeTime) { this.closeTime = closeTime; }

    public String getDayLabel() {
        return (dayOfWeek >= 1 && dayOfWeek <= 7) ? DAY_LABELS[dayOfWeek] : "?";
    }
}
