
package ec.edu.ups.upsglam.service;

import ec.edu.ups.upsglam.config.ProcessingProperties;
import ec.edu.ups.upsglam.exception.ProcessingServiceException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class ProcessingAdmissionServiceTest {

    private ProcessingAdmissionService service;

    private static final Duration TIMEOUT =
            Duration.ofSeconds(5);

    @BeforeEach
    void setUp() {

        ProcessingProperties properties =
                new ProcessingProperties(
                        20971520L,
                        52428800L,
                        4096,
                        4096,
                        2
                );

        service =
                new ProcessingAdmissionService(properties);
    }

    @Test
    void initialCapacityIsCorrect() {

        assertEquals(2, service.maximumRequests());
        assertEquals(2, service.availableRequests());
        assertEquals(0, service.activeRequests());
    }

    @Test
    void acceptsSuccessfulOperation() {

        StepVerifier.create(
                service.execute(
                        UUID.randomUUID(),
                        () -> Mono.just("SUCCESS")
                )
        )
        .expectNext("SUCCESS")
        .expectComplete()
        .verify(TIMEOUT);

        assertEquals(2, service.availableRequests());
    }

    @Test
    void acceptsTwoSimultaneousOperations() {

        Disposable first = service.execute(
                UUID.randomUUID(),
                () -> Mono.never()
        ).subscribe();

        Disposable second = service.execute(
                UUID.randomUUID(),
                () -> Mono.never()
        ).subscribe();

        try {

            assertEquals(2, service.activeRequests());
            assertEquals(0, service.availableRequests());

        } finally {

            first.dispose();
            second.dispose();
        }

        assertEquals(2, service.availableRequests());
    }

    @Test
    void rejectsThirdOperation() {

        Disposable first = service.execute(
                UUID.randomUUID(),
                () -> Mono.never()
        ).subscribe();

        Disposable second = service.execute(
                UUID.randomUUID(),
                () -> Mono.never()
        ).subscribe();

        UUID rejectedId = UUID.randomUUID();

        AtomicBoolean executed =
                new AtomicBoolean(false);

        try {

            StepVerifier.create(
                    service.execute(
                            rejectedId,
                            () -> {

                                executed.set(true);

                                return Mono.just("INVALID");
                            }
                    )
            )
            .expectErrorSatisfies(error -> {

                ProcessingServiceException exception =
                        assertInstanceOf(
                                ProcessingServiceException.class,
                                error
                        );

                assertEquals(
                        429,
                        exception.getHttpStatus()
                );

                assertEquals(
                        "SERVICE_BUSY",
                        exception.getCode()
                );

                assertEquals(
                        rejectedId,
                        exception.getJobId()
                );
            })
            .verify(TIMEOUT);

            assertFalse(executed.get());
            assertEquals(2, service.activeRequests());

        } finally {

            first.dispose();
            second.dispose();
        }
    }

    @Test
    void releasesPermitAfterError() {

        StepVerifier.create(
                service.execute(
                        UUID.randomUUID(),
                        () -> Mono.error(
                                new IllegalStateException(
                                        "TEST_ERROR"
                                )
                        )
                )
        )
        .expectError(IllegalStateException.class)
        .verify(TIMEOUT);

        assertEquals(2, service.availableRequests());
    }

    @Test
    void releasesPermitAfterCancellation() {

        StepVerifier.create(
                service.execute(
                        UUID.randomUUID(),
                        () -> Mono.never()
                )
        )
        .then(() ->
                assertEquals(
                        1,
                        service.activeRequests()
                )
        )
        .thenCancel()
        .verify(TIMEOUT);

        assertEquals(2, service.availableRequests());
    }

    @Test
    void releasesPermitAfterSynchronousException() {

        StepVerifier.create(
                service.execute(
                        UUID.randomUUID(),
                        () -> {

                            throw new IllegalStateException(
                                    "SYNCHRONOUS_ERROR"
                            );
                        }
                )
        )
        .expectError(IllegalStateException.class)
        .verify(TIMEOUT);

        assertEquals(2, service.availableRequests());
    }

    @Test
    void doesNotAcquireBeforeSubscription() {

        Mono<String> operation =
                service.execute(
                        UUID.randomUUID(),
                        () -> Mono.just("SUCCESS")
                );

        assertEquals(2, service.availableRequests());

        StepVerifier.create(operation)
                .expectNext("SUCCESS")
                .expectComplete()
                .verify(TIMEOUT);

        assertEquals(2, service.availableRequests());
    }

    @Test
    void recoversCapacityAfterSaturation() {

        Disposable first = service.execute(
                UUID.randomUUID(),
                () -> Mono.never()
        ).subscribe();

        Disposable second = service.execute(
                UUID.randomUUID(),
                () -> Mono.never()
        ).subscribe();

        try {

            assertEquals(0, service.availableRequests());

            first.dispose();

            assertEquals(1, service.availableRequests());

            StepVerifier.create(
                    service.execute(
                            UUID.randomUUID(),
                            () -> Mono.just("RECOVERED")
                    )
            )
            .expectNext("RECOVERED")
            .expectComplete()
            .verify(TIMEOUT);

        } finally {

            first.dispose();
            second.dispose();
        }

        assertEquals(2, service.availableRequests());
    }

    @Test
    void releasesPermitAfterEmptyCompletion() {

        StepVerifier.create(
                service.execute(
                        UUID.randomUUID(),
                        () -> Mono.empty()
                )
        )
        .expectComplete()
        .verify(TIMEOUT);

        assertEquals(2, service.availableRequests());
    }
}
