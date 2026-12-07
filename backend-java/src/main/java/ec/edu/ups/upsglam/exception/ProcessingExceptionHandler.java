
package ec.edu.ups.upsglam.exception;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ProcessingExceptionHandler {

    @ExceptionHandler(ProcessingServiceException.class)
    public ResponseEntity<Map<String, Object>>
    handleProcessingError(
            ProcessingServiceException error
    ) {

        Map<String, Object> body =
                new LinkedHashMap<>();

        body.put("status", "ERROR");

        body.put("code", error.getCode());

        body.put("message", error.getMessage());

        if (error.getJobId() != null) {

            body.put(
                    "job_id",
                    error.getJobId().toString()
            );
        }

        body.put(
                "timestamp",
                Instant.now().toString()
        );

        return ResponseEntity

                .status(error.getHttpStatus())

                .cacheControl(CacheControl.noStore())

                .body(body);
    }

    @ExceptionHandler(InputValidationException.class)
    public ResponseEntity<Map<String, Object>>
    handleInputError(
            InputValidationException error
    ) {

        Map<String, Object> body =
                new LinkedHashMap<>();

        body.put("status", "ERROR");

        body.put("code", error.getCode());

        body.put("message", error.getMessage());

        body.put(
                "timestamp",
                Instant.now().toString()
        );

        return ResponseEntity

                .status(error.getHttpStatus())

                .cacheControl(CacheControl.noStore())

                .body(body);
    }
}
