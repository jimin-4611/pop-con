package com.popcon.stay.domain;

/** [B-01] room_type 테이블 */
public class RoomType {

    public static final String ACTIVE = "ACTIVE";
    public static final String HIDDEN = "HIDDEN";

    private Long roomTypeId;
    private Long stayId;
    private String name;
    private String description;
    private int capacity;
    private int basePrice;
    private int roomCount;
    private String status;
    private int sortOrder;

    public Long getRoomTypeId() { return roomTypeId; }
    public void setRoomTypeId(Long roomTypeId) { this.roomTypeId = roomTypeId; }
    public Long getStayId() { return stayId; }
    public void setStayId(Long stayId) { this.stayId = stayId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public int getCapacity() { return capacity; }
    public void setCapacity(int capacity) { this.capacity = capacity; }
    public int getBasePrice() { return basePrice; }
    public void setBasePrice(int basePrice) { this.basePrice = basePrice; }
    public int getRoomCount() { return roomCount; }
    public void setRoomCount(int roomCount) { this.roomCount = roomCount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
}
