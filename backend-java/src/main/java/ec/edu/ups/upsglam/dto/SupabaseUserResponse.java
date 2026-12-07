
package ec.edu.ups.upsglam.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SupabaseUserResponse(
        UUID id
) {
}
