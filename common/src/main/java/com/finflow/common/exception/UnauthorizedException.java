package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class UnauthorizedException extends FinFlowException {

    public UnauthorizedException(String message) {
        super(ErrorCode.UNAUTHORIZED, 401, message);
    }
}
