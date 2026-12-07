package ec.edu.ups.upsglam.service;

import ec.edu.ups.upsglam.config.ProcessingProperties;
import ec.edu.ups.upsglam.exception.ProcessingServiceException;

import org.springframework.stereotype.Service;

import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

@Service
public class ProcessingAdmissionService {

    private final Semaphore permits;

    private final int maximum;

    public ProcessingAdmissionService(
            ProcessingProperties properties
    ) {

        this.maximum =
                properties.maxConcurrentRequests();

        this.permits =
                new Semaphore(maximum);
    }

    public <T> Mono<T> execute(
            UUID jobId,
            Supplier<Mono<T>> operation
    ) {

        return Mono.defer(() -> {

            Objects.requireNonNull(jobId);
            Objects.requireNonNull(operation);

            if (!permits.tryAcquire()) {

                return Mono.error(
                        new ProcessingServiceException(
                                429,
                                "SERVICE_BUSY",
                                "Limite de procesamiento alcanzado",
                                jobId
                        )
                );
            }

            return Mono.defer(operation)
                    .doFinally(signal -> permits.release());
        });
    }

    public int maximumRequests() {
        return maximum;
    }

    public int availableRequests() {
        return permits.availablePermits();
    }

    public int activeRequests() {
        return maximum - permits.availablePermits();
    }
}