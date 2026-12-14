package com.mlr.module.iot.service.video;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.NoTransactionException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

/**
 * 事务内「插入，撞唯一约束则视为已存在」。
 *
 * <p>MySQL 下一条语句撞唯一约束不影响同一事务的后续语句；PostgreSQL 下该事务随即整体作废，
 * 后续语句全部报 current transaction is aborted。所以插入前先建保存点，撞约束只回滚到保存点，
 * 两种数据库行为一致。没有活动事务时（如纯 Mock 单测）直接插入。</p>
 */
public final class VideoInsertGuard {

    private VideoInsertGuard() {
    }

    /** @return true 表示本次插入成功；false 表示唯一约束已存在同一记录 */
    public static boolean insertIgnoringDuplicate(Runnable insert) {
        TransactionStatus status;
        try {
            status = TransactionAspectSupport.currentTransactionStatus();
        } catch (NoTransactionException ex) {
            status = null;
        }
        if (status == null) {
            try {
                insert.run();
                return true;
            } catch (DuplicateKeyException ex) {
                return false;
            }
        }
        Object savepoint = status.createSavepoint();
        try {
            insert.run();
        } catch (DuplicateKeyException ex) {
            status.rollbackToSavepoint(savepoint);
            status.releaseSavepoint(savepoint);
            return false;
        }
        status.releaseSavepoint(savepoint);
        return true;
    }

}
