package com.popcon.event.domain;

/** event_link 테이블 (외부 예매처 링크) */
public class EventLink {

    private Long linkId;
    private Long eventId;
    private String provider;
    private String url;
    private Long sourceId;
    private int sortOrder;

    public Long getLinkId() { return linkId; }
    public void setLinkId(Long linkId) { this.linkId = linkId; }
    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public Long getSourceId() { return sourceId; }
    public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }

    /** http/https 링크만 화면에 링크로 노출 (javascript: 등 차단) */
    public boolean isSafeUrl() {
        return url != null && (url.startsWith("https://") || url.startsWith("http://"));
    }
}
