package com.popcon.ticketing.repository;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

@Repository
public class TicketingRegistrationRepository {
    private final EntityManager entityManager;

    public TicketingRegistrationRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public boolean isActiveOrganizer(long memberId) {
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(*)
                  FROM member m
                  JOIN member_partner_type p ON p.member_id = m.member_id
                 WHERE m.member_id = :memberId AND m.role = 'ROLE_PARTNER'
                   AND m.status = 'ACTIVE' AND p.partner_type = 'ORGANIZER'
                """)
                .setParameter("memberId", memberId)
                .getSingleResult();
        return count.longValue() == 1;
    }

    /** [A-02] 정지된 회원인지 (주최사 확인에 실패했을 때 이유를 알려 주려고) */
    public boolean isSuspended(long memberId) {
        Number count = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(*) FROM member WHERE member_id = :memberId AND status = 'SUSPENDED'
                """)
                .setParameter("memberId", memberId)
                .getSingleResult();
        return count.longValue() == 1;
    }

    public void save(Object entity) {
        entityManager.persist(entity);
    }

    /** 같은 트랜잭션에서 MyBatis로 이어 쓰기 전에 JPA가 쥔 변경을 DB로 내보낸다 (AGENTS.md 3장) */
    public void flush() {
        entityManager.flush();
    }
}
