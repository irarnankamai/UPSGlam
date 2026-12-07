package ec.edu.ups.upsglam.exception;

import java.util.UUID;

public class ProcessingServiceException
        extends RuntimeException {

    private final int httpStatus;

    private final String code;

    private final UUID jobId;

    public ProcessingServiceException(
            int httpStatus,
            String code,
            String message,
            UUID jobId
    ) {

        super(message);

        this.httpStatus = httpStatus;
        this.code = code;
        this.jobId = jobId;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getCode() {
        return code;
    }

    public UUID getJobId() {
        return jobId;
    }
}