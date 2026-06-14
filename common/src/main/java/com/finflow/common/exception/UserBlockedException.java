package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class UserBlockedException extends FinFlowException {

    public UserBlockedException(String message) {
        super(ErrorCode.USER_BLOCKED, 403, message);
    }
}
