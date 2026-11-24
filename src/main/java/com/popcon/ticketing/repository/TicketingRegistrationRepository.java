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

    public void save(Object entity) {
        entityManager.persist(entity);
    }
}
