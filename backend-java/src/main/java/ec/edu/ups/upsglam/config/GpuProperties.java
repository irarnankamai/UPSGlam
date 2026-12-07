
package ec.edu.ups.upsglam.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "upsglam.gpu")
public record GpuProperties(

        @NotBlank
        String baseUrl,

        @NotBlank
        String internalApiKey

) {

    @Override
    public String toString() {
        return "GpuProperties[" +
                "baseUrl=" + baseUrl +
                ", internalApiKey=[PROTECTED]]";
    }
}
