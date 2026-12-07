
package ec.edu.ups.upsglam.exception;

public class InputValidationException
        extends RuntimeException {

    private final int httpStatus;

    private final String code;

    public InputValidationException(

            int httpStatus,

            String code,

            String message

    ) {

        super(message);

        this.httpStatus = httpStatus;

        this.code = code;
    }

    public int getHttpStatus() {

        return httpStatus;
    }

    public String getCode() {

        return code;
    }
}
