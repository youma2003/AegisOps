package io.aegisops.core.ws;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Everything an AegisOps app needs at its HTTP door, switched on by adding core-ws to the app.
 * <ul>
 *   <li>{@link TraceIdFilter} before everything else;</li>
 *   <li>stateless JWT security: every path needs a valid token except
 *       {@link AegisSecurityProperties#allPublicPaths()};</li>
 *   <li>roles from the token's {@code roles} claim, with ADMIN &gt; SRE &gt; VIEWER, so
 *       {@code @PreAuthorize("hasRole('VIEWER')")} also lets SRE and ADMIN in;</li>
 *   <li>problem+json for 401, 403 and every controller error.</li>
 * </ul>
 * An app that needs more (M1's API key filter) declares its own {@link SecurityFilterChain}; the beans here stay.
 */
@AutoConfiguration(beforeName = {
        "org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration",
        "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration",
        "org.springframework.boot.security.oauth2.server.resource.autoconfigure.web.OAuth2ResourceServerWebSecurityAutoConfiguration",
        "org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration"})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(AegisSecurityProperties.class)
@EnableMethodSecurity
public class CoreWsAutoConfiguration {

    /** Name of the JWT claim that holds the role names, e.g. {@code ["ADMIN"]}. */
    public static final String ROLES_CLAIM = "roles";

    @Bean
    public FilterRegistrationBean<TraceIdFilter> traceIdFilter() {
        FilterRegistrationBean<TraceIdFilter> registration = new FilterRegistrationBean<>(new TraceIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.addUrlPatterns("/*");
        return registration;
    }

    @Bean
    @ConditionalOnMissingBean
    public ProblemResponses problemResponses(ObjectProvider<JsonMapper> json) {
        return new ProblemResponses(json.getIfAvailable(() -> JsonMapper.builder().build()));
    }

    @Bean
    @ConditionalOnMissingBean
    public ProblemExceptionHandler problemExceptionHandler() {
        return new ProblemExceptionHandler();
    }

    @Bean
    @ConditionalOnMissingBean
    public SecurityProblemHandlers securityProblemHandlers(ProblemResponses problems) {
        return new SecurityProblemHandlers(problems);
    }

    /** Checks the HS256 signature, the expiry and the issuer. */
    @Bean
    @ConditionalOnMissingBean
    public JwtDecoder jwtDecoder(AegisSecurityProperties properties) {
        AegisSecurityProperties.Jwt jwt = properties.jwt();
        SecretKeySpec key = new SecretKeySpec(jwt.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(jwt.issuer()));
        return decoder;
    }

    /** {@code roles: ["ADMIN"]} becomes the authority {@code ROLE_ADMIN}; the principal name is {@code sub}. */
    @Bean
    @ConditionalOnMissingBean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(ROLES_CLAIM);
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }

    /** ADMIN can do everything SRE can, SRE everything VIEWER can. Used by URL rules and {@code @PreAuthorize}. */
    @Bean
    @ConditionalOnMissingBean
    public static RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.fromHierarchy("ROLE_ADMIN > ROLE_SRE\nROLE_SRE > ROLE_VIEWER");
    }

    @Bean
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    public SecurityFilterChain aegisSecurityFilterChain(HttpSecurity http, AegisSecurityProperties properties,
                                                        JwtDecoder decoder, JwtAuthenticationConverter converter,
                                                        SecurityProblemHandlers handlers) throws Exception {
        String[] open = properties.allPublicPaths().toArray(String[]::new);
        http
                .csrf(AbstractHttpConfigurer::disable)          // no cookies, no sessions: nothing to forge
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.requestMatchers(open).permitAll().anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.decoder(decoder).jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(handlers)
                        .accessDeniedHandler(handlers))
                .exceptionHandling(e -> e.authenticationEntryPoint(handlers).accessDeniedHandler(handlers));
        return http.build();
    }
}
