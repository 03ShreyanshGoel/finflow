package com.finflow.common.exception;

import com.finflow.common.constants.ErrorCode;

public class KycNotVerifiedException extends FinFlowException {

    public KycNotVerifiedException(String message) {
        super(ErrorCode.KYC_NOT_VERIFIED, 403, message);
    }
}
