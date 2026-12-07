
package ec.edu.ups.upsglam.security;

import java.security.Principal;
import java.util.Objects;
import java.util.UUID;

public record AuthenticatedUser(
        UUID id
) implements Principal {

    public AuthenticatedUser {
        Objects.requireNonNull(
                id,
                "El identificador del usuario es obligatorio"
        );
    }

    @Override
    public String getName() {
        return id.toString();
    }
}
