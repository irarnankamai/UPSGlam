package ec.edu.ups.upsglam.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record GpuHealthResponse(

        String status,

        String service,

        String version,

        @JsonProperty("gpu_ready")
        boolean gpuReady

) {
}