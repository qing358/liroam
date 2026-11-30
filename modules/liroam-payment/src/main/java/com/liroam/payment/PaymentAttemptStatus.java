package com.liroam.payment;

import com.liroam.common.state.StateMachine;

public enum PaymentAttemptStatus {
    CREATED,
    SUCCEEDED,
    CLOSED,
    EXPIRED,
    DUPLICATE_REFUNDED,
    FAILED;

    public static final StateMachine<PaymentAttemptStatus> MACHINE = StateMachine.of(PaymentAttemptStatus.class)
            .allow(CREATED, SUCCEEDED, CLOSED, EXPIRED, DUPLICATE_REFUNDED, FAILED)
            .build();

    public boolean isTerminal() {
        return this != CREATED;
    }
}
