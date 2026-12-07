
package ec.edu.ups.upsglam.config;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "upsglam.http")
public record HttpProperties(

        @Min(1)
        int connectTimeoutMs,

        @Min(1)
        int supabaseTimeoutSeconds,

        @Min(1)
        int gpuTimeoutSeconds

) {
}
