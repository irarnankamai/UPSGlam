package ec.edu.ups.upsglam.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record JobHistoryResponse(

        UUID id,

        @JsonProperty("user_id")
        UUID userId,

        @JsonProperty("image_id")
        UUID imageId,

        String filter,

        String status,

        Integer width,

        Integer height,

        @JsonProperty("block_x")
        Integer blockX,

        @JsonProperty("block_y")
        Integer blockY,

        @JsonProperty("block_z")
        Integer blockZ,

        @JsonProperty("grid_x")
        Integer gridX,

        @JsonProperty("grid_y")
        Integer gridY,

        @JsonProperty("grid_z")
        Integer gridZ,

        @JsonProperty("total_threads")
        Long totalThreads,

        @JsonProperty("kernel_ms")
        Double kernelMs,

        @JsonProperty("processing_ms")
        Double processingMs,

        @JsonProperty("gpu_name")
        String gpuName,

        Map<String, Object> parameters,

        @JsonProperty("output_bytes")
        Long outputBytes,

        @JsonProperty("output_sha256")
        String outputSha256,

        @JsonProperty("error_code")
        String errorCode,

        @JsonProperty("error_message")
        String errorMessage,

        @JsonProperty("created_at")
        Instant createdAt,

        @JsonProperty("started_at")
        Instant startedAt,

        @JsonProperty("finished_at")
        Instant finishedAt

) {

    @JsonProperty("result_url")
    public String resultUrl() {

        if (!"SUCCESS".equals(status)) {
            return null;
        }

        return "/api/v1/jobs/" + id + "/result";
    }
}