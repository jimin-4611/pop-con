package com.popcon.member.dto;

/** 관리자 대시보드: 회원 수 집계 (member 테이블) */
public class AdminMemberSummary {

    private long total;
    private long active;
    private long suspended;
    private long withdrawn;
    private long partners;
    private long admins;
    private long joinedRecently;

    public long getTotal() { return total; }
    public void setTotal(long total) { this.total = total; }
    public long getActive() { return active; }
    public void setActive(long active) { this.active = active; }
    public long getSuspended() { return suspended; }
    public void setSuspended(long suspended) { this.suspended = suspended; }
    public long getWithdrawn() { return withdrawn; }
    public void setWithdrawn(long withdrawn) { this.withdrawn = withdrawn; }
    public long getPartners() { return partners; }
    public void setPartners(long partners) { this.partners = partners; }
    public long getAdmins() { return admins; }
    public void setAdmins(long admins) { this.admins = admins; }
    public long getJoinedRecently() { return joinedRecently; }
    public void setJoinedRecently(long joinedRecently) { this.joinedRecently = joinedRecently; }
}
