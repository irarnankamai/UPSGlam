
package ec.edu.ups.upsglam.service;

import ec.edu.ups.upsglam.client.GpuClient;
import ec.edu.ups.upsglam.client.SupabaseDatabaseClient;
import ec.edu.ups.upsglam.client.SupabaseStorageClient;

import ec.edu.ups.upsglam.config.ProcessingProperties;

import ec.edu.ups.upsglam.dto.DatabaseRowResponse;
import ec.edu.ups.upsglam.dto.GpuInfoResponse;
import ec.edu.ups.upsglam.dto.GpuMetricsResponse;
import ec.edu.ups.upsglam.dto.GpuProcessingResponse;
import ec.edu.ups.upsglam.dto.ProcessingJobResponse;

import ec.edu.ups.upsglam.exception.GpuServiceException;
import ec.edu.ups.upsglam.exception.InputValidationException;
import ec.edu.ups.upsglam.exception.ProcessingServiceException;
import ec.edu.ups.upsglam.exception.SupabaseServiceException;

import ec.edu.ups.upsglam.model.ValidatedFilter;
import ec.edu.ups.upsglam.model.ValidatedGpuResult;
import ec.edu.ups.upsglam.model.ValidatedInputImage;

import ec.edu.ups.upsglam.validation.FilterInputValidator;
import ec.edu.ups.upsglam.validation.ImageInputValidator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.InOrder;

import org.springframework.http.MediaType;

import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProcessingOrchestrationServiceTest {

    private static final Duration TIMEOUT =
            Duration.ofSeconds(10);

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final String GPU_NAME =
            "NVIDIA GeForce RTX 3070";

    private static final String SHA =
            "a".repeat(64);

    private static final byte[] ORIGINAL =
            {1, 2, 3, 4};

    private static final byte[] PROCESSED =
            {5, 6, 7, 8};

    private ProcessingAdmissionService admission;

    private ImageInputValidator imageValidator;

    private FilterInputValidator filterValidator;

    private SupabaseDatabaseClient database;

    private SupabaseStorageClient storage;

    private GpuClient gpuClient;

    private GpuProcessingService gpuService;

    private ProcessingOrchestrationService service;

    private ValidatedInputImage image;

    private ValidatedFilter filter;

    @BeforeEach
    void setUp() {

        admission = new ProcessingAdmissionService(
                new ProcessingProperties(
                        20971520L,
                        52428800L,
                        4096,
                        4096,
                        2
                )
        );

        imageValidator = mock(ImageInputValidator.class);

        filterValidator = mock(FilterInputValidator.class);

        database = mock(SupabaseDatabaseClient.class);

        storage = mock(SupabaseStorageClient.class);

        gpuClient = mock(GpuClient.class);

        gpuService = mock(GpuProcessingService.class);

        service = new ProcessingOrchestrationService(
                admission,
                imageValidator,
                filterValidator,
                database,
                storage,
                gpuClient,
                gpuService
        );

        image = new ValidatedInputImage(
                "original.jpg",
                MediaType.IMAGE_JPEG,
                "jpg",
                ORIGINAL,
                415,
                739,
                SHA
        );

        filter = new ValidatedFilter(
                "gaussian",
                null,
                null
        );

        configureSuccessfulFlow();
    }

    // =====================================================
    // CONFIGURACION DE RESPUESTAS SIMULADAS
    // =====================================================

    private void configureSuccessfulFlow() {

        when(filterValidator.validate(
                eq("gaussian"),
                isNull(),
                isNull()
        )).thenReturn(filter);

        when(imageValidator.validate(
                eq("original.jpg"),
                eq(MediaType.IMAGE_JPEG),
                any(byte[].class)
        )).thenReturn(image);

        when(database.createPendingJob(
                any(UUID.class),
                eq(USER_ID),
                eq(filter)
        )).thenAnswer(invocation -> Mono.just(
                new DatabaseRowResponse(
                        invocation.getArgument(0),
                        USER_ID,
                        "PENDING"
                )
        ));

        when(storage.uploadOriginal(
                eq(USER_ID),
                any(UUID.class),
                eq("jpg"),
                eq(MediaType.IMAGE_JPEG),
                any(byte[].class)
        )).thenAnswer(invocation -> {

            UUID imageId = invocation.getArgument(1);

            return Mono.just(
                    USER_ID + "/" + imageId + "/original.jpg"
            );
        });

        when(database.insertImage(
                any(UUID.class),
                eq(USER_ID),
                eq(image),
                anyString()
        )).thenAnswer(invocation -> Mono.just(
                new DatabaseRowResponse(
                        invocation.getArgument(0),
                        USER_ID,
                        null
                )
        ));

        when(database.markProcessing(
                any(UUID.class),
                eq(USER_ID),
                any(UUID.class)
        )).thenAnswer(invocation -> Mono.just(
                new DatabaseRowResponse(
                        invocation.getArgument(0),
                        USER_ID,
                        "PROCESSING"
                )
        ));

        when(gpuClient.info()).thenReturn(
                Mono.just(
                        new GpuInfoResponse(
                                GPU_NAME,
                                List.of(8, 6),
                                List.of(12, 8, 0),
                                8589410304L,
                                List.of(
                                        "mean",
                                        "sharpen",
                                        "laplacian",
                                        "gaussian",
                                        "sepia",
                                        "ups"
                                )
                        )
                )
        );

        when(gpuService.process(
                any(UUID.class),
                eq(USER_ID),
                eq("gaussian"),
                any(byte[].class),
                eq(MediaType.IMAGE_JPEG),
                isNull(),
                isNull()
        )).thenAnswer(invocation -> Mono.just(
                gpuResult(
                        invocation.getArgument(0),
                        415,
                        739
                )
        ));

        when(storage.uploadProcessed(
                eq(USER_ID),
                any(UUID.class),
                any(byte[].class)
        )).thenAnswer(invocation -> {

            UUID jobId = invocation.getArgument(1);

            return Mono.just(
                    USER_ID + "/" + jobId + "/result.png"
            );
        });

        when(database.markSuccess(
                any(UUID.class),
                eq(USER_ID),
                any(ValidatedGpuResult.class),
                anyString(),
                eq(GPU_NAME)
        )).thenAnswer(invocation -> Mono.just(
                new DatabaseRowResponse(
                        invocation.getArgument(0),
                        USER_ID,
                        "SUCCESS"
                )
        ));

        when(database.markFailed(
                any(UUID.class),
                eq(USER_ID),
                anyString(),
                anyString()
        )).thenAnswer(invocation -> Mono.just(
                new DatabaseRowResponse(
                        invocation.getArgument(0),
                        USER_ID,
                        "FAILED"
                )
        ));

        when(database.markRejected(
                any(UUID.class),
                eq(USER_ID),
                anyString(),
                anyString()
        )).thenAnswer(invocation -> Mono.just(
                new DatabaseRowResponse(
                        invocation.getArgument(0),
                        USER_ID,
                        "REJECTED"
                )
        ));
    }

    private ValidatedGpuResult gpuResult(
            UUID jobId,
            int width,
            int height
    ) {

        int gridX = (width + 15) / 16;

        int gridY = (height + 15) / 16;

        long threads = 256L * gridX * gridY;

        GpuMetricsResponse metrics =
                new GpuMetricsResponse(
                        "gaussian",
                        width,
                        height,
                        List.of(16, 16, 1),
                        List.of(gridX, gridY, 1),
                        threads,
                        1.5,
                        80.0,
                        "SUCCESS",
                        null,
                        null,
                        null,
                        null,
                        null
                );

        GpuProcessingResponse response =
                new GpuProcessingResponse(
                        jobId,
                        USER_ID,
                        "SUCCESS",
                        "gaussian",
                        "image/png",
                        "BQYHCA==",
                        (long) PROCESSED.length,
                        SHA,
                        metrics
                );

        return new ValidatedGpuResult(
                response,
                PROCESSED
        );
    }

    private Mono<ProcessingJobResponse> process() {

        return service.process(
                USER_ID,
                "original.jpg",
                MediaType.IMAGE_JPEG,
                ORIGINAL,
                "gaussian",
                null,
                null
        );
    }

    private void expectError(
            Mono<ProcessingJobResponse> operation,
            int status,
            String code
    ) {

        StepVerifier.create(operation)

                .expectErrorSatisfies(error -> {

                    ProcessingServiceException ex =
                            assertInstanceOf(
                                    ProcessingServiceException.class,
                                    error
                            );

                    assertEquals(
                            status,
                            ex.getHttpStatus()
                    );

                    assertEquals(
                            code,
                            ex.getCode()
                    );

                    assertNotNull(ex.getJobId());
                })

                .verify(TIMEOUT);
    }

    // =====================================================
    // ORQ-01: PROCESAMIENTO EXITOSO
    // =====================================================

    @Test
    void completesSuccessfulProcessing() {

        StepVerifier.create(process())

                .assertNext(response -> {

                    assertNotNull(response.jobId());
                    assertNotNull(response.imageId());

                    assertEquals(
                            USER_ID,
                            response.userId()
                    );

                    assertEquals(
                            "SUCCESS",
                            response.status()
                    );

                    assertEquals(
                            "gaussian",
                            response.filter()
                    );

                    assertEquals(
                            GPU_NAME,
                            response.gpuName()
                    );

                    assertEquals(
                            312832L,
                            response.metrics()
                                    .totalThreads()
                                    .longValue()
                    );

                    assertEquals(
                            SHA,
                            response.outputSha256()
                    );

                    assertEquals(
                            PROCESSED.length,
                            response.outputBytes()
                    );

                    assertEquals(
                            "/api/v1/jobs/"
                                    + response.jobId()
                                    + "/result",
                            response.resultUrl()
                    );
                })

                .expectComplete()

                .verify(TIMEOUT);

        verify(database, never()).markFailed(
                any(),
                any(),
                anyString(),
                anyString()
        );
    }

    // =====================================================
    // ORQ-02: ORDEN DE OPERACIONES
    // =====================================================

    @Test
    void executesOperationsInCorrectOrder() {

        StepVerifier.create(process())
                .expectNextCount(1)
                .expectComplete()
                .verify(TIMEOUT);

        InOrder order = inOrder(
                filterValidator,
                imageValidator,
                database,
                storage,
                gpuClient,
                gpuService
        );

        order.verify(filterValidator).validate(
                eq("gaussian"),
                isNull(),
                isNull()
        );

        order.verify(imageValidator).validate(
                anyString(),
                eq(MediaType.IMAGE_JPEG),
                any(byte[].class)
        );

        order.verify(database).createPendingJob(
                any(),
                eq(USER_ID),
                eq(filter)
        );

        order.verify(storage).uploadOriginal(
                eq(USER_ID),
                any(),
                eq("jpg"),
                eq(MediaType.IMAGE_JPEG),
                any(byte[].class)
        );

        order.verify(database).insertImage(
                any(),
                eq(USER_ID),
                eq(image),
                anyString()
        );

        order.verify(database).markProcessing(
                any(),
                eq(USER_ID),
                any()
        );

        order.verify(gpuClient).info();

        order.verify(gpuService).process(
                any(),
                eq(USER_ID),
                eq("gaussian"),
                any(byte[].class),
                eq(MediaType.IMAGE_JPEG),
                isNull(),
                isNull()
        );

        order.verify(storage).uploadProcessed(
                eq(USER_ID),
                any(),
                any(byte[].class)
        );

        order.verify(database).markSuccess(
                any(),
                eq(USER_ID),
                any(),
                anyString(),
                eq(GPU_NAME)
        );
    }

    // =====================================================
    // ORQ-03: FILTRO INVALIDO
    // =====================================================

    @Test
    void rejectsInvalidFilterBeforePersistence() {

        when(filterValidator.validate(
                eq("gaussian"),
                isNull(),
                isNull()
        )).thenThrow(
                new InputValidationException(
                        422,
                        "INVALID_FILTER",
                        "Filtro invalido"
                )
        );

        expectError(
                process(),
                422,
                "INVALID_FILTER"
        );

        verifyNoInteractions(
                imageValidator,
                database,
                storage,
                gpuClient,
                gpuService
        );
    }

    // =====================================================
    // ORQ-04: IMAGEN INVALIDA
    // =====================================================

    @Test
    void rejectsInvalidImageBeforePersistence() {

        when(imageValidator.validate(
                anyString(),
                any(),
                any(byte[].class)
        )).thenThrow(
                new InputValidationException(
                        415,
                        "UNSUPPORTED_FORMAT",
                        "Formato no permitido"
                )
        );

        expectError(
                process(),
                415,
                "UNSUPPORTED_FORMAT"
        );

        verifyNoInteractions(
                database,
                storage,
                gpuClient,
                gpuService
        );
    }

    // =====================================================
    // ORQ-05: ERROR AL CREAR PENDING
    // =====================================================

    @Test
    void handlesPendingCreationFailure() {

        when(database.createPendingJob(
                any(),
                eq(USER_ID),
                eq(filter)
        )).thenReturn(
                Mono.error(
                        new SupabaseServiceException(
                                503,
                                "DATABASE_UNAVAILABLE",
                                "Base de datos no disponible"
                        )
                )
        );

        expectError(
                process(),
                503,
                "DATABASE_UNAVAILABLE"
        );

        verify(database).markFailed(
                any(),
                eq(USER_ID),
                eq("DATABASE_UNAVAILABLE"),
                anyString()
        );

        verifyNoInteractions(
                storage,
                gpuClient,
                gpuService
        );
    }

    // =====================================================
    // ORQ-06: ERROR AL ALMACENAR ORIGINAL
    // =====================================================

    @Test
    void handlesOriginalStorageFailure() {

        when(storage.uploadOriginal(
                eq(USER_ID),
                any(),
                eq("jpg"),
                eq(MediaType.IMAGE_JPEG),
                any(byte[].class)
        )).thenReturn(
                Mono.error(
                        new SupabaseServiceException(
                                503,
                                "STORAGE_UNAVAILABLE",
                                "Storage no disponible"
                        )
                )
        );

        expectError(
                process(),
                503,
                "STORAGE_UNAVAILABLE"
        );

        verify(database).markFailed(
                any(),
                eq(USER_ID),
                eq("STORAGE_UNAVAILABLE"),
                anyString()
        );

        verify(database, never()).insertImage(
                any(),
                any(),
                any(),
                anyString()
        );

        verifyNoInteractions(
                gpuClient,
                gpuService
        );
    }

    // =====================================================
    // ORQ-07: ERROR GPU
    // =====================================================

    @Test
    void persistsFailedAfterGpuError() {

        simulateGpuError(
                502,
                "GPU_SERVICE_ERROR"
        );

        expectError(
                process(),
                502,
                "GPU_SERVICE_ERROR"
        );

        verify(database).markFailed(
                any(),
                eq(USER_ID),
                eq("GPU_SERVICE_ERROR"),
                anyString()
        );

        verify(storage, never()).uploadProcessed(
                any(),
                any(),
                any(byte[].class)
        );

        verify(database, never()).markSuccess(
                any(),
                any(),
                any(),
                anyString(),
                anyString()
        );
    }

    // =====================================================
    // ORQ-08: GPU SATURADA
    // =====================================================

    @Test
    void persistsRejectedWhenGpuIsBusy() {

        simulateGpuError(
                429,
                "GPU_BUSY"
        );

        expectError(
                process(),
                429,
                "GPU_BUSY"
        );

        verify(database).markRejected(
                any(),
                eq(USER_ID),
                eq("GPU_BUSY"),
                anyString()
        );

        verify(database, never()).markFailed(
                any(),
                any(),
                anyString(),
                anyString()
        );
    }

    private void simulateGpuError(
            int status,
            String code
    ) {

        when(gpuService.process(
                any(),
                eq(USER_ID),
                eq("gaussian"),
                any(byte[].class),
                eq(MediaType.IMAGE_JPEG),
                isNull(),
                isNull()
        )).thenReturn(
                Mono.error(
                        new GpuServiceException(
                                status,
                                code,
                                "Error GPU simulado"
                        )
                )
        );
    }

    // =====================================================
    // ORQ-09: DIMENSIONES INCONSISTENTES
    // =====================================================

    @Test
    void rejectsInconsistentGpuDimensions() {

        when(gpuService.process(
                any(),
                eq(USER_ID),
                eq("gaussian"),
                any(byte[].class),
                eq(MediaType.IMAGE_JPEG),
                isNull(),
                isNull()
        )).thenAnswer(invocation -> Mono.just(
                gpuResult(
                        invocation.getArgument(0),
                        100,
                        100
                )
        ));

        expectError(
                process(),
                502,
                "GPU_DIMENSION_MISMATCH"
        );

        verify(database).markFailed(
                any(),
                eq(USER_ID),
                eq("GPU_DIMENSION_MISMATCH"),
                anyString()
        );

        verify(storage, never()).uploadProcessed(
                any(),
                any(),
                any(byte[].class)
        );
    }

    // =====================================================
    // ORQ-10: ERROR AL ALMACENAR RESULTADO
    // =====================================================

    @Test
    void handlesProcessedStorageFailure() {

        when(storage.uploadProcessed(
                eq(USER_ID),
                any(),
                any(byte[].class)
        )).thenReturn(
                Mono.error(
                        new SupabaseServiceException(
                                503,
                                "STORAGE_UNAVAILABLE",
                                "Error al almacenar resultado"
                        )
                )
        );

        expectError(
                process(),
                503,
                "STORAGE_UNAVAILABLE"
        );

        verify(database).markFailed(
                any(),
                eq(USER_ID),
                eq("STORAGE_UNAVAILABLE"),
                anyString()
        );

        verify(database, never()).markSuccess(
                any(),
                any(),
                any(),
                anyString(),
                anyString()
        );
    }

    // =====================================================
    // ORQ-11: ERROR AL PERSISTIR SUCCESS
    // =====================================================

    @Test
    void handlesSuccessPersistenceFailure() {

        when(database.markSuccess(
                any(),
                eq(USER_ID),
                any(),
                anyString(),
                eq(GPU_NAME)
        )).thenReturn(
                Mono.error(
                        new SupabaseServiceException(
                                503,
                                "DATABASE_UNAVAILABLE",
                                "Persistencia no confirmada"
                        )
                )
        );

        expectError(
                process(),
                503,
                "DATABASE_UNAVAILABLE"
        );

        verify(database).markFailed(
                any(),
                eq(USER_ID),
                eq("DATABASE_UNAVAILABLE"),
                anyString()
        );

        // No eliminar un resultado cuya escritura
        // en PostgreSQL pudo completarse remotamente.

        verify(storage, never()).deleteProcessed(
                any(),
                any()
        );
    }

    // =====================================================
    // ORQ-12: ERROR AL REGISTRAR ESTADO TERMINAL
    // =====================================================

    @Test
    void preservesOriginalErrorIfTerminalUpdateFails() {

        simulateGpuError(
                502,
                "GPU_SERVICE_ERROR"
        );

        when(database.markFailed(
                any(),
                eq(USER_ID),
                anyString(),
                anyString()
        )).thenReturn(
                Mono.error(
                        new SupabaseServiceException(
                                503,
                                "DATABASE_UNAVAILABLE",
                                "Error de persistencia"
                        )
                )
        );

        expectError(
                process(),
                502,
                "GPU_SERVICE_ERROR"
        );

        verify(database).markFailed(
                any(),
                eq(USER_ID),
                eq("GPU_SERVICE_ERROR"),
                anyString()
        );
    }

    // =====================================================
    // ORQ-13: SATURACION DEL BACKEND
    // =====================================================

    @Test
    void rejectsRequestWhenBackendIsSaturated() {

        Disposable first = admission.execute(
                UUID.randomUUID(),
                () -> Mono.never()
        ).subscribe();

        Disposable second = admission.execute(
                UUID.randomUUID(),
                () -> Mono.never()
        ).subscribe();

        try {

            expectError(
                    process(),
                    429,
                    "SERVICE_BUSY"
            );

            verifyNoInteractions(
                    filterValidator,
                    imageValidator,
                    database,
                    storage,
                    gpuClient,
                    gpuService
            );

        } finally {

            first.dispose();

            second.dispose();
        }

        assertEquals(
                2,
                admission.availableRequests()
        );
    }

    // =====================================================
    // ORQ-14: SUSCRIPCION REPETIDA
    // =====================================================

    @Test
    void doesNotDuplicateProcessingForSameMono() {

        Mono<ProcessingJobResponse> operation =
                process();

        ProcessingJobResponse first =
                operation.block(TIMEOUT);

        ProcessingJobResponse second =
                operation.block(TIMEOUT);

        assertNotNull(first);

        assertNotNull(second);

        assertEquals(
                first.jobId(),
                second.jobId()
        );

        assertEquals(
                first.imageId(),
                second.imageId()
        );

        verify(database, times(1)).createPendingJob(
                any(),
                eq(USER_ID),
                eq(filter)
        );

        verify(gpuService, times(1)).process(
                any(),
                eq(USER_ID),
                eq("gaussian"),
                any(byte[].class),
                eq(MediaType.IMAGE_JPEG),
                isNull(),
                isNull()
        );

        verify(database, times(1)).markSuccess(
                any(),
                eq(USER_ID),
                any(),
                anyString(),
                eq(GPU_NAME)
        );
    }

    // =====================================================
    // ORQ-15: DESCONEXION DEL CONSUMIDOR
    // =====================================================

    @Test
    void continuesProcessingAfterConsumerCancellation()
            throws Exception {

        CountDownLatch gpuStarted =
                new CountDownLatch(1);

        Sinks.One<ValidatedGpuResult> gpuCompletion =
                Sinks.one();

        UUID[] capturedJob = new UUID[1];

        when(gpuService.process(
                any(),
                eq(USER_ID),
                eq("gaussian"),
                any(byte[].class),
                eq(MediaType.IMAGE_JPEG),
                isNull(),
                isNull()
        )).thenAnswer(invocation -> {

            capturedJob[0] =
                    invocation.getArgument(0);

            gpuStarted.countDown();

            return gpuCompletion.asMono();
        });

        Mono<ProcessingJobResponse> operation =
                process();

        Disposable consumer =
                operation.subscribe();

        try {

            assertTrue(
                    gpuStarted.await(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            assertEquals(
                    1,
                    admission.activeRequests()
            );

            consumer.dispose();

            // El procesamiento sigue admitido aunque
            // el consumidor haya cancelado.

            assertEquals(
                    1,
                    admission.activeRequests()
            );

            assertEquals(
                    Sinks.EmitResult.OK,
                    gpuCompletion.tryEmitValue(
                            gpuResult(
                                    capturedJob[0],
                                    415,
                                    739
                            )
                    )
            );

            StepVerifier.create(operation)

                    .assertNext(response -> {

                        assertEquals(
                                capturedJob[0],
                                response.jobId()
                        );

                        assertEquals(
                                "SUCCESS",
                                response.status()
                        );
                    })

                    .expectComplete()

                    .verify(TIMEOUT);

            verify(database, times(1)).markSuccess(
                    any(),
                    eq(USER_ID),
                    any(),
                    anyString(),
                    eq(GPU_NAME)
            );

        } finally {

            consumer.dispose();

            gpuCompletion.tryEmitError(
                    new IllegalStateException(
                            "TEST_CLEANUP"
                    )
            );
        }
    }
}
