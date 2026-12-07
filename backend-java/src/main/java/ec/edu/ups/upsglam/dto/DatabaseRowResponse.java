
package ec.edu.ups.upsglam.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DatabaseRowResponse(

        UUID id,

        @JsonProperty("user_id")
        UUID userId,

        String status

) {
}
