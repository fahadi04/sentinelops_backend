package com.sentinelops.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class ApiInfoController {
    private final String applicationVersion;
    public ApiInfoController(@Value("${sentinelops.application-version}") String applicationVersion) {
        this.applicationVersion = applicationVersion;
    }

    @GetMapping("/info")
    public Map<String, String> info() {
        return Map.of("name", "SentinelOps", "apiVersion", "v1", "applicationVersion", applicationVersion, "phase", "phase7");
    }
}
