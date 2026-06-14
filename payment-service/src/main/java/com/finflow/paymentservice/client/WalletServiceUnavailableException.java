package com.finflow.paymentservice.client;

import com.finflow.common.constants.ErrorCode;
import com.finflow.common.exception.FinFlowException;

public class WalletServiceUnavailableException extends FinFlowException {

    public WalletServiceUnavailableException(String message, Throwable cause) {
        super(ErrorCode.INTERNAL_ERROR, 503, message);
        initCause(cause);
    }
}
