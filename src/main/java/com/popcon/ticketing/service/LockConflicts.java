package com.popcon.ticketing.service;

import org.springframework.dao.CannotAcquireLockException;

import java.sql.SQLException;

/** [T-06] 잠금을 얻지 못한 DB 오류인지 (NOWAIT 즉시 실패, 잠금 대기 시간 초과) */
final class LockConflicts {
    /** MySQL ER_LOCK_NOWAIT: FOR UPDATE NOWAIT 대상 행을 다른 트랜잭션이 잠그고 있음 */
    static final int MYSQL_LOCK_NOWAIT = 3572;
    /** MySQL ER_LOCK_WAIT_TIMEOUT */
    static final int MYSQL_LOCK_WAIT_TIMEOUT = 1205;

    private LockConflicts() {}

    static boolean isLockBusy(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof CannotAcquireLockException) return true;
            if (t instanceof SQLException sql
                    && (sql.getErrorCode() == MYSQL_LOCK_NOWAIT || sql.getErrorCode() == MYSQL_LOCK_WAIT_TIMEOUT)) {
                return true;
            }
            if (t.getCause() == t) break;
        }
        return false;
    }
}
