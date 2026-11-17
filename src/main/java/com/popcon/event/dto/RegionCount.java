package com.popcon.event.dto;

/** 지역 탭: 지역 코드·이름과 진행 중 행사 수 */
public class RegionCount {

    private String regionCode;
    private String name;
    private int eventCount;

    public String getRegionCode() { return regionCode; }
    public void setRegionCode(String regionCode) { this.regionCode = regionCode; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getEventCount() { return eventCount; }
    public void setEventCount(int eventCount) { this.eventCount = eventCount; }
}
