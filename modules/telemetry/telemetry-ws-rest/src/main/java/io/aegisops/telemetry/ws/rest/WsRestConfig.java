package io.aegisops.telemetry.ws.rest;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * Registers the two filters. API keys from configuration, e.g. (never commit real keys: use env variables)
 * <pre>
 * aegis.security.api-keys.dashboard=${DASHBOARD_API_KEY}
 * </pre>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WsRestConfig.SecurityProperties.class)
public class WsRestConfig {

    @Bean
    TraceIdFilter traceIdFilter() {
        return new TraceIdFilter();
    }

    @Bean
    ApiKeyAuthFilter apiKeyAuthFilter(SecurityProperties properties) {
        return new ApiKeyAuthFilter(properties.apiKeys() == null ? Map.of() : properties.apiKeys());
    }

    /** name → key */
    @ConfigurationProperties("aegis.security")
    public record SecurityProperties(Map<String, String> apiKeys) {
    }
}
