package ec.edu.ups.upsglam.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record GpuErrorResponse(

        Detail detail

) {

    public record Detail(

            String code,

            String message,

            @JsonProperty("request_id")
            String requestId

    ) {
    }
}