package com.trustdesk.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "trustdesk")
public record TrustDeskProperties(String dataDir, boolean seedOnStartup, String businessTimezone, Auth auth, Ai ai,
                                  Eval eval) {

    /** Policy windows are counted in calendar days of the store's own time zone. */
    public java.time.ZoneId businessZone() {
        return java.time.ZoneId.of(businessTimezone == null ? "Asia/Kolkata" : businessTimezone);
    }

    public record Auth(String agentToken, String managerToken) {}

    public record Ai(String provider, String baseUrl, String apiKey, String model,
                     Duration connectTimeout, Duration readTimeout, int maxRetries) {

        public boolean isMock() {
            return provider == null || provider.isBlank() || "mock".equalsIgnoreCase(provider);
        }
    }

    public record Eval(String casesFile, boolean judgeEnabled) {}
}
