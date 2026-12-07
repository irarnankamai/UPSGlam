
package ec.edu.ups.upsglam.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record GpuProcessingResponse(

        @JsonProperty("request_id")
        UUID requestId,

        @JsonProperty("user_id")
        UUID userId,

        String status,

        String filter,

        @JsonProperty("content_type")
        String contentType,

        @JsonProperty("image_base64")
        String imageBase64,

        @JsonProperty("output_bytes")
        Long outputBytes,

        String sha256,

        GpuMetricsResponse metrics

) {

    @Override
    public String toString() {

        return "GpuProcessingResponse["

                + "requestId=" + requestId

                + ", userId=" + userId

                + ", status=" + status

                + ", filter=" + filter

                + ", contentType=" + contentType

                + ", outputBytes=" + outputBytes

                + ", sha256=" + sha256

                + ", imageBase64=[OMITIDA]"

                + "]";
    }
}
