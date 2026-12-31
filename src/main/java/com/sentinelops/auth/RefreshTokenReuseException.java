package com.sentinelops.auth;

import com.sentinelops.common.ApiException;
import org.springframework.http.HttpStatus;

public class RefreshTokenReuseException extends ApiException {
    public RefreshTokenReuseException() { super(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_REUSE", "Session is no longer valid"); }
}
