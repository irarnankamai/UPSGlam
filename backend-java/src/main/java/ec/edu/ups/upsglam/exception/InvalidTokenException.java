
package ec.edu.ups.upsglam.exception;

import org.springframework.security.core.AuthenticationException;

public class InvalidTokenException
        extends AuthenticationException {

    public InvalidTokenException() {
        super("Token de autenticacion invalido");
    }
}
