package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class UserNotFoundException extends FinFlowException {

    public UserNotFoundException(String message) {
        super(ErrorCode.USER_NOT_FOUND, 404, message);
    }
}
