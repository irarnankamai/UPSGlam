package ec.edu.ups.upsglam.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record GpuInfoResponse(

        String gpu,

        @JsonProperty("compute_capability")
        List<Integer> computeCapability,

        @JsonProperty("cuda_version")
        List<Integer> cudaVersion,

        @JsonProperty("memory_bytes")
        long memoryBytes,

        List<String> filters

) {
}