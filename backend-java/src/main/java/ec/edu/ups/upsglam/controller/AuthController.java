
package ec.edu.ups.upsglam.controller;

import ec.edu.ups.upsglam.security.AuthenticatedUser;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import reactor.core.publisher.Mono;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    @GetMapping("/me")
    public Mono<Map<String, Object>> currentUser(
            Authentication authentication) {

        if (authentication == null
                || !authentication.isAuthenticated()) {

            return Mono.error(
                    new ResponseStatusException(
                            HttpStatus.UNAUTHORIZED,
                            "Usuario no autenticado"
                    )
            );
        }

        if (!(authentication.getPrincipal()
                instanceof AuthenticatedUser user)) {

            return Mono.error(
                    new ResponseStatusException(
                            HttpStatus.UNAUTHORIZED,
                            "Identidad de usuario invalida"
                    )
            );
        }

        return Mono.just(
                Map.<String, Object>of(
                        "user_id", user.id().toString(),
                        "authenticated", true,
                        "provider", "supabase"
                )
        );
    }
}
