
package ec.edu.ups.upsglam.exception;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;

@RestControllerAdvice
public class GpuExceptionHandler {

    @ExceptionHandler(GpuServiceException.class)
    public ResponseEntity<Map<String, Object>> handleGpuError(

            GpuServiceException exception

    ) {

        Map<String, Object> body = Map.of(

                "status", "ERROR",

                "code", exception.getCode(),

                "message", exception.getMessage(),

                "timestamp", Instant.now().toString()
        );

        return ResponseEntity

                .status(exception.getHttpStatus())

                .cacheControl(CacheControl.noStore())

                .body(body);
    }
}
