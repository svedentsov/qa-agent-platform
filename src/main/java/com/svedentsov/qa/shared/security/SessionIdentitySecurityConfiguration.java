package com.svedentsov.qa.shared.security;

import com.svedentsov.qa.shared.security.auth.ApiAwareAuthenticationEntryPoint;
import com.svedentsov.qa.shared.security.auth.AuthSecurityProperties;
import com.svedentsov.qa.shared.security.auth.JsonAccessDeniedHandler;
import com.svedentsov.qa.shared.security.auth.SessionAuthenticationService;
import com.svedentsov.qa.iam.security.SessionFreshnessWebFilter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.security.web.server.csrf.CookieServerCsrfTokenRepository;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRepository;
import org.springframework.security.web.server.csrf.ServerCsrfTokenRequestAttributeHandler;
import org.springframework.web.server.session.CookieWebSessionIdResolver;
import org.springframework.web.server.session.WebSessionIdResolver;

/**
 * Security for the local login mode. Browser sessions keep CSRF protection enabled;
 * {@link CsrfTokenCookieWebFilter} makes the token available to the single-page UI.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@EnableConfigurationProperties(AuthSecurityProperties.class)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class SessionIdentitySecurityConfiguration {

    private static final String BROWSER_CSRF_COOKIE_NAME = "XSRF-TOKEN";

    @Bean
    SessionAuthenticationService sessionAuthenticationService(
            ReactiveUserDetailsService userDetailsService,
            ObjectProvider<PasswordEncoder> passwordEncoder
    ) {
        return new SessionAuthenticationService(userDetailsService, passwordEncoder);
    }

    @Bean
    ServerSecurityContextRepository sessionSecurityContextRepository() {
        return new WebSessionServerSecurityContextRepository();
    }

    @Bean
    ServerCsrfTokenRepository sessionCsrfTokenRepository(AuthSecurityProperties properties) {
        AuthSecurityProperties.Cookie cookie = properties.getCsrfCookie();
        if (!BROWSER_CSRF_COOKIE_NAME.equals(cookie.getName())) {
            throw new IllegalStateException(
                    "The CSRF cookie name is fixed by the browser contract: " + BROWSER_CSRF_COOKIE_NAME
            );
        }
        validateCookiePolicy(cookie, false);
        CookieServerCsrfTokenRepository repository = CookieServerCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieName(cookie.getName());
        repository.setCookieCustomizer(builder -> builder
                .path(cookie.getPath())
                .httpOnly(false)
                .secure(cookie.isSecure())
                .sameSite(cookie.getSameSite()));
        return repository;
    }

    @Bean
    WebSessionIdResolver webSessionIdResolver(AuthSecurityProperties properties) {
        AuthSecurityProperties.Cookie cookie = properties.getSessionCookie();
        validateCookiePolicy(cookie, true);
        CookieWebSessionIdResolver resolver = new CookieWebSessionIdResolver();
        resolver.setCookieName(cookie.getName());
        resolver.addCookieInitializer(builder -> builder
                .path(cookie.getPath())
                .httpOnly(true)
                .secure(cookie.isSecure())
                .sameSite(cookie.getSameSite()));
        return resolver;
    }

    @Bean
    SecurityWebFilterChain sessionIdentitySecurityWebFilterChain(
            ServerHttpSecurity http,
            SessionAuthenticationService authenticationService,
            ServerSecurityContextRepository securityContextRepository,
            ServerCsrfTokenRepository csrfTokenRepository,
            ApiAwareAuthenticationEntryPoint authenticationEntryPoint,
            JsonAccessDeniedHandler accessDeniedHandler,
            ObjectProvider<SessionFreshnessWebFilter> freshnessFilter
    ) {
        freshnessFilter.ifAvailable(filter -> http.addFilterAfter(
                filter, SecurityWebFiltersOrder.SECURITY_CONTEXT_SERVER_WEB_EXCHANGE
        ));
        return http
                .authenticationManager(authenticationService.authenticationManager())
                .securityContextRepository(securityContextRepository)
                .cors(Customizer.withDefaults())
                .headers(BrowserSecurityHeaders::configure)
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        .accessDeniedHandler(accessDeniedHandler)
                        // The single-page UI returns the raw value from the XSRF-TOKEN cookie.
                        // Do not require the masked server-rendered form-token format here.
                        .csrfTokenRequestHandler(new ServerCsrfTokenRequestAttributeHandler())
                )
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers("/actuator/health").permitAll()
                        .pathMatchers(HttpMethod.GET,
                                "/", "/login", "/login/**", "/index.html", "/favicon.ico",
                                "/manifest.webmanifest", "/assets/**", "/audit", "/audit/**", "/error",
                                "/api/v1/auth/me"
                        ).permitAll()
                        .pathMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .anyExchange().authenticated()
                )
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                // The JSON endpoint is the only password entry point. Keeping Basic or
                // form-login enabled would bypass its per-user/IP throttling and error contract.
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .build();
    }

    private void validateCookiePolicy(AuthSecurityProperties.Cookie cookie, boolean requireHttpOnly) {
        if (requireHttpOnly && !cookie.isHttpOnly()) {
            throw new IllegalStateException("The session cookie must remain HttpOnly");
        }
        if ("none".equalsIgnoreCase(cookie.getSameSite()) && !cookie.isSecure()) {
            throw new IllegalStateException("SameSite=None cookies must also be Secure");
        }
    }
}
