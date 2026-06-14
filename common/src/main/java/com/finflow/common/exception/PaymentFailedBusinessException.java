package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class PaymentFailedBusinessException extends FinFlowException {

    public PaymentFailedBusinessException(String message) {
        super(ErrorCode.PAYMENT_FAILED, 502, message);
    }
}
