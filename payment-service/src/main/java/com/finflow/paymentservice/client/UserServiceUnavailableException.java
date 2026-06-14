package com.finflow.paymentservice.client;

import com.finflow.common.constants.ErrorCode;
import com.finflow.common.exception.FinFlowException;

public class UserServiceUnavailableException extends FinFlowException {

    public UserServiceUnavailableException(String message, Throwable cause) {
        super(ErrorCode.INTERNAL_ERROR, 503, message);
        initCause(cause);
    }
}
