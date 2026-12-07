package ec.edu.ups.upsglam.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record DownloadAuthorizationResponse(

        @JsonProperty("job_id")
        UUID jobId,

        @JsonProperty("owner_id")
        UUID ownerId,

        @JsonProperty("storage_path")
        String storagePath,

        @JsonProperty("content_type")
        String contentType,

        @JsonProperty("output_bytes")
        Long outputBytes,

        @JsonProperty("output_sha256")
        String outputSha256,

        @JsonProperty("is_owner")
        boolean isOwner,

        @JsonProperty("is_published")
        boolean isPublished

) {}