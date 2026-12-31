package com.sentinelops.organization;

import com.sentinelops.common.ApiException;
import org.springframework.http.HttpStatus;

public class InvitationExpiredException extends ApiException {
    public InvitationExpiredException() { super(HttpStatus.GONE, "INVITATION_EXPIRED", "Invitation has expired"); }
}
