package com.sentinelops.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncidentContextServiceTest {
    private final IncidentContextService contexts = new IncidentContextService(null, new ObjectMapper(), 12_000);

    @Test
    void redactsCredentialsBearerTokensPersonalEmailsAndPhoneNumbers() {
        String safe = contexts.sanitize("Authorization: Bearer abc.def, password=correct-horse, contact sam@example.com, call +1 (555) 010-0999", 2000);

        assertThat(safe).doesNotContain("abc.def", "correct-horse", "sam@example.com", "555");
        assertThat(safe).contains("[REDACTED]", "[REDACTED_EMAIL]", "[REDACTED_PHONE]");
    }

    @Test
    void trimsLargeProviderBoundStrings() {
        String safe = contexts.sanitize("x".repeat(50), 10);
        assertThat(safe).hasSizeLessThan(40).startsWith("x".repeat(10)).contains("truncated");
    }
}
