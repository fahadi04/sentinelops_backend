package com.sentinelops;

import com.sentinelops.common.ApiInfoController;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiInfoControllerTest {
    @Test
    void reportsPhaseAndVersionWithoutEnvironmentDetails() {
        var response = new ApiInfoController("0.1.0-SNAPSHOT").info();

        assertThat(response).containsEntry("name", "SentinelOps")
                .containsEntry("apiVersion", "v1")
                .containsEntry("applicationVersion", "0.1.0-SNAPSHOT")
                .containsEntry("phase", "phase2");
    }
}
