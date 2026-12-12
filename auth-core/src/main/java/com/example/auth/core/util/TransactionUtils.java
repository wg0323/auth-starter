package com.example.auth.core.util;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 事务提交后执行动作，避免回滚后缓存已变更。
 */
public final class TransactionUtils {

    private TransactionUtils() {
    }

    /**
     * 有事务时挂到 afterCommit，无事务时立即执行。
     *
     * @param action 动作
     */
    public static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
