
package ec.edu.ups.upsglam.config;

import ec.edu.ups.upsglam.exception.AuthServiceUnavailableException;
import ec.edu.ups.upsglam.security.BearerTokenConverter;
import ec.edu.ups.upsglam.security.SupabaseAuthenticationManager;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;

import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.AuthenticationWebFilter;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;

@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(
            ServerHttpSecurity http,
            SupabaseAuthenticationManager authenticationManager,
            BearerTokenConverter tokenConverter
    ) {

        AuthenticationWebFilter authenticationFilter =
                new AuthenticationWebFilter(
                        authenticationManager
                );

        authenticationFilter
                .setServerAuthenticationConverter(
                        tokenConverter
                );

        authenticationFilter
                .setSecurityContextRepository(
                        NoOpServerSecurityContextRepository
                                .getInstance()
                );

        authenticationFilter
                .setAuthenticationFailureHandler(
                        (webFilterExchange, exception) -> {

                            var response =
                                    webFilterExchange
                                            .getExchange()
                                            .getResponse();

                            if (
                                    exception instanceof
                                            AuthServiceUnavailableException
                            ) {

                                response.setStatusCode(
                                        HttpStatus.SERVICE_UNAVAILABLE
                                );

                            } else {

                                response.setStatusCode(
                                        HttpStatus.UNAUTHORIZED
                                );

                                response.getHeaders().set(
                                        "WWW-Authenticate",
                                        "Bearer"
                                );
                            }

                            return response.setComplete();
                        }
                );

        return http

                .csrf(csrf -> csrf.disable())

                .formLogin(form -> form.disable())

                .httpBasic(basic -> basic.disable())

                .logout(logout -> logout.disable())

                .requestCache(cache -> cache.disable())

                .securityContextRepository(
                        NoOpServerSecurityContextRepository
                                .getInstance()
                )

                .addFilterAt(
                        authenticationFilter,
                        SecurityWebFiltersOrder.AUTHENTICATION
                )

                .exceptionHandling(exceptions -> exceptions

                        .authenticationEntryPoint(
                                (exchange, exception) -> {

                                    exchange.getResponse()
                                            .setStatusCode(
                                                    HttpStatus.UNAUTHORIZED
                                            );

                                    exchange.getResponse()
                                            .getHeaders()
                                            .set(
                                                    "WWW-Authenticate",
                                                    "Bearer"
                                            );

                                    return exchange.getResponse()
                                            .setComplete();
                                }
                        )

                        .accessDeniedHandler(
                                (exchange, exception) -> {

                                    exchange.getResponse()
                                            .setStatusCode(
                                                    HttpStatus.FORBIDDEN
                                            );

                                    return exchange.getResponse()
                                            .setComplete();
                                }
                        )
                )

                .authorizeExchange(exchanges -> exchanges

                        .pathMatchers(
                                HttpMethod.GET,
                                "/actuator/health",
                                "/actuator/health/liveness",
                                "/actuator/health/readiness",
                                "/api/v1/system/status"
                        )
                        .permitAll()

                        .pathMatchers(
                                "/actuator/**"
                        )
                        .denyAll()

                        .pathMatchers(
                                "/api/v1/**"
                        )
                        .authenticated()

                        .anyExchange()
                        .denyAll()
                )

                .build();
    }
}
