package io.aegisops.shield.ws.rest;

import io.aegisops.core.ws.ProblemResponses;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import java.time.Clock;

/**
 * shield's own filters, right after core-ws's TraceIdFilter and before security and the controllers:
 * the compliance headers on every API answer, then the login rate limit.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LoginRateLimitProperties.class)
public class ShieldRestConfiguration {

    @Bean
    public FilterRegistrationBean<LoginRateLimitFilter> loginRateLimitFilter(
            LoginRateLimitProperties properties, ProblemResponses problems, ObjectProvider<Clock> clock) {
        LoginRateLimitFilter filter =
                new LoginRateLimitFilter(properties, problems, clock.getIfAvailable(Clock::systemUTC));
        FilterRegistrationBean<LoginRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        registration.addUrlPatterns(LoginRateLimitFilter.LOGIN_PATH);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<ComplianceHeaderFilter> complianceHeaderFilter() {
        FilterRegistrationBean<ComplianceHeaderFilter> registration =
                new FilterRegistrationBean<>(new ComplianceHeaderFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        registration.addUrlPatterns("/api/*");
        return registration;
    }
}
