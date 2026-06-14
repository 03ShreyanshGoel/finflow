package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public abstract class FinFlowException extends RuntimeException {

    private final ErrorCode errorCode;
    private final int httpStatus;

    protected FinFlowException(ErrorCode errorCode, int httpStatus, String message) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
