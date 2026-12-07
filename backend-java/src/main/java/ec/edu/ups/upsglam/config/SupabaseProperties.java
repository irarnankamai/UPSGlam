
package ec.edu.ups.upsglam.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "upsglam.supabase")
public record SupabaseProperties(

        @NotBlank
        String url,

        @NotBlank
        String publishableKey,

        @NotBlank
        String secretKey

) {

    @Override
    public String toString() {
        return "SupabaseProperties[" +
                "url=" + url +
                ", publishableKey=[PROTECTED]" +
                ", secretKey=[PROTECTED]]";
    }
}
