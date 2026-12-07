package ec.edu.ups.upsglam.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record ProcessingJobResponse(

        @JsonProperty("job_id")
        UUID jobId,

        @JsonProperty("user_id")
        UUID userId,

        @JsonProperty("image_id")
        UUID imageId,

        String filter,

        String status,

        @JsonProperty("gpu_name")
        String gpuName,

        GpuMetricsResponse metrics,

        @JsonProperty("output_bytes")
        long outputBytes,

        @JsonProperty("output_sha256")
        String outputSha256,

        @JsonProperty("result_url")
        String resultUrl

) {
}