package io.aegisops.telemetry.ws.rest;

import io.aegisops.core.ws.ProblemResponses;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import java.util.List;
import java.util.Map;

/**
 * Registers telemetry's own filter, right after core-ws's TraceIdFilter and before security. API keys come from the
 * configuration (never commit real keys: use env variables):
 * <pre>
 * aegis.security.api-keys.probe=${PROBE_API_KEY:}
 * </pre>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WsRestConfig.SecurityProperties.class)
public class WsRestConfig {

    @Bean
    FilterRegistrationBean<ApiKeyAuthFilter> apiKeyAuthFilter(SecurityProperties properties, ProblemResponses problems) {
        ApiKeyAuthFilter filter = new ApiKeyAuthFilter(
                properties.apiKeys() == null ? List.of() : properties.apiKeys().values(), problems);
        FilterRegistrationBean<ApiKeyAuthFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        registration.addUrlPatterns(ApiKeyAuthFilter.PROBE_PATHS);
        return registration;
    }

    /** name → key */
    @ConfigurationProperties("aegis.security")
    public record SecurityProperties(Map<String, String> apiKeys) {
    }
}
