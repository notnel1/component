package com.company.componentreport.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Company SSO (OpenID Connect) login. The browser only gets a session cookie; tokens stay on the server.
 * Everyone who signs in can see and do everything (no roles yet, per the plan).
 * With app.security.enable-login=false, anyone can read without signing in, but every change
 * (POST/PUT/PATCH/DELETE) still needs a signed-in user, so "started by"/"added by" stay real names.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AppProperties properties) throws Exception {
        if (!properties.security().enabled()) {
            // Local development only: no login, everyone is "Local developer".
            http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                    .csrf(csrf -> csrf.disable());
            return http.build();
        }

        boolean enableLogin = properties.security().enableLogin();
        http.authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/api/webhooks/**", "/actuator/health/**", "/error").permitAll();
                    if (!enableLogin) {
                        // Optional sign-in: reads are open, changes still need a signed-in user.
                        auth.requestMatchers(HttpMethod.GET, "/**").permitAll();
                        auth.requestMatchers(HttpMethod.HEAD, "/**").permitAll();
                    }
                    auth.anyRequest().authenticated();
                })
                .oauth2Login(Customizer.withDefaults())
                .logout(logout -> logout.logoutSuccessUrl("/"))
                // The React app reads the XSRF-TOKEN cookie and sends it back as X-XSRF-TOKEN.
                .csrf(csrf -> csrf.spa().ignoringRequestMatchers("/api/webhooks/**"))
                // API calls get a plain 401 instead of a redirect to the SSO page.
                .exceptionHandling(ex -> ex.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                        PathPatternRequestMatcher.withDefaults().matcher("/api/**")));
        return http.build();
    }
}
