package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class ValidationException extends FinFlowException {

    public ValidationException(String message) {
        super(ErrorCode.VALIDATION_ERROR, 400, message);
    }
}
