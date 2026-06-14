package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class DuplicateRequestException extends FinFlowException {

    public DuplicateRequestException(String message) {
        super(ErrorCode.DUPLICATE_REQUEST, 409, message);
    }
}
