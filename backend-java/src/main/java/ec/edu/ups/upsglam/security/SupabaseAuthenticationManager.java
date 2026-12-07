
package ec.edu.ups.upsglam.security;

import java.util.List;

import ec.edu.ups.upsglam.client.SupabaseAuthClient;
import ec.edu.ups.upsglam.exception.InvalidTokenException;

import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;

@Component
public class SupabaseAuthenticationManager
        implements ReactiveAuthenticationManager {

    private final SupabaseAuthClient authClient;

    public SupabaseAuthenticationManager(
            SupabaseAuthClient authClient
    ) {
        this.authClient = authClient;
    }

    @Override
    public Mono<Authentication> authenticate(
            Authentication authentication
    ) {

        if (
                authentication == null ||
                !(authentication.getCredentials()
                        instanceof String token) ||
                token.isBlank()
        ) {

            return Mono.error(
                    new InvalidTokenException()
            );
        }

        return authClient.validateToken(token)

                .map(user ->
                        (Authentication)
                                UsernamePasswordAuthenticationToken
                                        .authenticated(
                                                user,
                                                null,
                                                List.of(
                                                        new SimpleGrantedAuthority(
                                                                "ROLE_USER"
                                                        )
                                                )
                                        )
                );
    }
}
