package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class InsufficientBalanceException extends FinFlowException {

    public InsufficientBalanceException(String message) {
        super(ErrorCode.INSUFFICIENT_BALANCE, 422, message);
    }
}
