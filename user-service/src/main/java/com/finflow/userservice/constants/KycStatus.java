package com.finflow.userservice.constants;

public final class KycStatus {
    private KycStatus() {}

    public static final String PENDING = "PENDING";
    public static final String VERIFIED = "VERIFIED";
    public static final String BLOCKED = "BLOCKED";

    public static boolean isValid(String value) {
        return PENDING.equals(value) || VERIFIED.equals(value) || BLOCKED.equals(value);
    }
}
