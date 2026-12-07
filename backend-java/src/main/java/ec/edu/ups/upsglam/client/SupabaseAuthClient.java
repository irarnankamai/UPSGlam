
package ec.edu.ups.upsglam.client;

import java.time.Duration;

import ec.edu.ups.upsglam.config.HttpProperties;
import ec.edu.ups.upsglam.dto.SupabaseUserResponse;
import ec.edu.ups.upsglam.exception.AuthServiceUnavailableException;
import ec.edu.ups.upsglam.exception.InvalidTokenException;
import ec.edu.ups.upsglam.security.AuthenticatedUser;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Mono;

@Component
public class SupabaseAuthClient {

    private final WebClient webClient;
    private final HttpProperties httpProperties;

    public SupabaseAuthClient(
            @Qualifier("supabaseAuthWebClient")
            WebClient webClient,
            HttpProperties httpProperties
    ) {
        this.webClient = webClient;
        this.httpProperties = httpProperties;
    }

    public Mono<AuthenticatedUser> validateToken(
            String accessToken
    ) {

        if (
                accessToken == null ||
                accessToken.isBlank() ||
                accessToken.length() > 16384
        ) {
            return Mono.error(
                    new InvalidTokenException()
            );
        }

        return webClient

                .get()

                .uri("/auth/v1/user")

                .headers(headers ->
                        headers.setBearerAuth(accessToken)
                )

                .exchangeToMono(response -> {

                    int status =
                            response.statusCode().value();

                    if (status == 200) {

                        return response.bodyToMono(
                                SupabaseUserResponse.class
                        );
                    }

                    if (
                            status == 400 ||
                            status == 401 ||
                            status == 403
                    ) {

                        return response.releaseBody()
                                .then(Mono.error(
                                        new InvalidTokenException()
                                ));
                    }

                    return response.releaseBody()
                            .then(Mono.error(
                                    new AuthServiceUnavailableException()
                            ));
                })

                .switchIfEmpty(
                        Mono.error(
                                new AuthServiceUnavailableException()
                        )
                )

                .flatMap(user -> {

                    if (user.id() == null) {

                        return Mono.error(
                                new AuthServiceUnavailableException()
                        );
                    }

                    return Mono.just(
                            new AuthenticatedUser(user.id())
                    );
                })

                .timeout(
                        Duration.ofSeconds(
                                httpProperties
                                        .supabaseTimeoutSeconds()
                        )
                )

                .onErrorMap(
                        error ->
                                !(error instanceof InvalidTokenException) &&
                                !(error instanceof AuthServiceUnavailableException),
                        error ->
                                new AuthServiceUnavailableException()
                );
    }
}
