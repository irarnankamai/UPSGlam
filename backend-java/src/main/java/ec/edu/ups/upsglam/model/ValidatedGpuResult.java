package ec.edu.ups.upsglam.model;

import ec.edu.ups.upsglam.dto.GpuProcessingResponse;

public record ValidatedGpuResult(

        GpuProcessingResponse response,

        byte[] imageBytes

) {

    @Override
    public String toString() {

        return "ValidatedGpuResult["

                + "requestId=" + response.requestId()

                + ", filter=" + response.filter()

                + ", outputBytes=" + imageBytes.length

                + "]";
    }
}