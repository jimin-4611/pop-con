package com.popcon.event.dto;

import java.time.LocalDate;

/** 일정 캘린더 (C-04) 칸 하나 */
public class CalendarDay {

    private final LocalDate date;
    private final boolean inMonth;
    private final boolean today;
    private final boolean selected;
    /** 이날 시작하는 행사 수 */
    private final int openCount;
    /** 이날 끝나는 행사 수 */
    private final int closeCount;

    public CalendarDay(LocalDate date, boolean inMonth, boolean today, boolean selected,
                       int openCount, int closeCount) {
        this.date = date;
        this.inMonth = inMonth;
        this.today = today;
        this.selected = selected;
        this.openCount = openCount;
        this.closeCount = closeCount;
    }

    public LocalDate getDate() { return date; }
    public boolean isInMonth() { return inMonth; }
    public boolean isToday() { return today; }
    public boolean isSelected() { return selected; }
    public int getOpenCount() { return openCount; }
    public int getCloseCount() { return closeCount; }
    public int getDayOfMonth() { return date.getDayOfMonth(); }
    /** 1=월 … 7=일 */
    public int getDayOfWeek() { return date.getDayOfWeek().getValue(); }
}
