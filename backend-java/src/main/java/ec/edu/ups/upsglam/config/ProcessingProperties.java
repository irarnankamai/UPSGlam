
package ec.edu.ups.upsglam.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "upsglam.processing")
public record ProcessingProperties(

        @Min(1)
        @Max(20971520)
        long maxFileBytes,

        @Min(1)
        @Max(52428800)
        long maxOutputBytes,

        @Min(1)
        @Max(4096)
        int maxWidth,

        @Min(1)
        @Max(4096)
        int maxHeight,

        @Min(1)
        int maxConcurrentRequests

) {
}
