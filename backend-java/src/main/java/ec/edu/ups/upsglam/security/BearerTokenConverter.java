
package ec.edu.ups.upsglam.security;

import java.util.List;
import java.util.regex.Pattern;

import ec.edu.ups.upsglam.exception.InvalidTokenException;

import org.springframework.http.HttpHeaders;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;

import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

@Component
public class BearerTokenConverter
        implements ServerAuthenticationConverter {

    private static final int MAX_TOKEN_LENGTH = 16384;

    private static final Pattern JWT_PATTERN =
            Pattern.compile(
                    "^[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+$"
            );

    @Override
    public Mono<Authentication> convert(
            ServerWebExchange exchange
    ) {

        List<String> headers =
                exchange.getRequest()
                        .getHeaders()
                        .get(HttpHeaders.AUTHORIZATION);

        if (headers == null || headers.isEmpty()) {
            return Mono.empty();
        }

        if (headers.size() != 1) {
            return Mono.error(
                    new InvalidTokenException()
            );
        }

        String authorization = headers.getFirst();

        if (
                authorization == null ||
                !authorization.regionMatches(
                        true,
                        0,
                        "Bearer ",
                        0,
                        7
                )
        ) {

            return Mono.error(
                    new InvalidTokenException()
            );
        }

        String token =
                authorization.substring(7).trim();

        if (
                token.isBlank() ||
                token.length() > MAX_TOKEN_LENGTH ||
                !JWT_PATTERN.matcher(token).matches()
        ) {

            return Mono.error(
                    new InvalidTokenException()
            );
        }

        return Mono.just(
                UsernamePasswordAuthenticationToken
                        .unauthenticated(
                                "bearer",
                                token
                        )
        );
    }
}
