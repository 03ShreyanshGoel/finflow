package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class WalletNotFoundException extends FinFlowException {

    public WalletNotFoundException(String message) {
        super(ErrorCode.WALLET_NOT_FOUND, 404, message);
    }
}
