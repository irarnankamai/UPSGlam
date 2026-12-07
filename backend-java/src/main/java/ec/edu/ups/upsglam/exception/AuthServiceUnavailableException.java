
package ec.edu.ups.upsglam.exception;

import org.springframework.security.authentication.AuthenticationServiceException;

public class AuthServiceUnavailableException
        extends AuthenticationServiceException {

    public AuthServiceUnavailableException() {
        super("Servicio de autenticacion no disponible");
    }
}
