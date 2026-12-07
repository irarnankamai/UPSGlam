package ec.edu.ups.upsglam.dto;

import java.util.List;

public record GpuFiltersResponse(

        int total,

        List<GpuFilterResponse> filters

) {
}