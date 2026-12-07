
package ec.edu.ups.upsglam.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record GpuMetricsResponse(

        String filter,

        Integer width,

        Integer height,

        List<Integer> block,

        List<Integer> grid,

        @JsonProperty("total_threads")
        Long totalThreads,

        @JsonProperty("kernel_ms")
        Double kernelMs,

        @JsonProperty("processing_ms")
        Double processingMs,

        String status,

        @JsonProperty("logo_width")
        Integer logoWidth,

        @JsonProperty("logo_height")
        Integer logoHeight,

        @JsonProperty("offset_x")
        Integer offsetX,

        @JsonProperty("offset_y")
        Integer offsetY,

        Double opacity

) {
}
