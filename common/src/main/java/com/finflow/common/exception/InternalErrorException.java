package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class InternalErrorException extends FinFlowException {

    public InternalErrorException(String message) {
        super(ErrorCode.INTERNAL_ERROR, 500, message);
    }

    public InternalErrorException(String message, Throwable cause) {
        super(ErrorCode.INTERNAL_ERROR, 500, message);
        initCause(cause);
    }
}
