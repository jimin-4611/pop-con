package com.popcon.seller.domain;

import java.time.LocalDateTime;

/** [E-02] product_link 테이블. 판매처 상품의 외부 구매 링크 */
public class ProductLink {

    public static final String VISIBLE = "VISIBLE";
    public static final String HIDDEN = "HIDDEN";

    private Long linkId;
    private Long sellerId;
    private String title;
    private String imageUrl;
    private Integer price;
    private String externalUrl;
    private String status;
    private long clickCount;
    private int wishCount;
    /** 조회 전용: 최근 {@code Policy.SELLER_CLICK_STAT_DAYS}일 클릭 수 (product_click_daily 합) */
    private long recentClickCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getLinkId() { return linkId; }
    public void setLinkId(Long linkId) { this.linkId = linkId; }
    public Long getSellerId() { return sellerId; }
    public void setSellerId(Long sellerId) { this.sellerId = sellerId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
    public Integer getPrice() { return price; }
    public void setPrice(Integer price) { this.price = price; }
    public String getExternalUrl() { return externalUrl; }
    public void setExternalUrl(String externalUrl) { this.externalUrl = externalUrl; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public long getClickCount() { return clickCount; }
    public void setClickCount(long clickCount) { this.clickCount = clickCount; }
    public int getWishCount() { return wishCount; }
    public void setWishCount(int wishCount) { this.wishCount = wishCount; }
    public long getRecentClickCount() { return recentClickCount; }
    public void setRecentClickCount(long recentClickCount) { this.recentClickCount = recentClickCount; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
