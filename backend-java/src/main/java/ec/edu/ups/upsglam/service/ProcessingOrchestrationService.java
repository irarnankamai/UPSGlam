
package ec.edu.ups.upsglam.service;

import ec.edu.ups.upsglam.client.GpuClient;
import ec.edu.ups.upsglam.client.SupabaseDatabaseClient;
import ec.edu.ups.upsglam.client.SupabaseStorageClient;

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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class ProcessingOrchestrationService {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    ProcessingOrchestrationService.class
            );

    private final ProcessingAdmissionService admission;

    private final ImageInputValidator imageValidator;

    private final FilterInputValidator filterValidator;

    private final SupabaseDatabaseClient database;

    private final SupabaseStorageClient storage;

    private final GpuClient gpuClient;

    private final GpuProcessingService gpuService;

    public ProcessingOrchestrationService(
            ProcessingAdmissionService admission,
            ImageInputValidator imageValidator,
            FilterInputValidator filterValidator,
            SupabaseDatabaseClient database,
            SupabaseStorageClient storage,
            GpuClient gpuClient,
            GpuProcessingService gpuService
    ) {

        this.admission = admission;
        this.imageValidator = imageValidator;
        this.filterValidator = filterValidator;
        this.database = database;
        this.storage = storage;
        this.gpuClient = gpuClient;
        this.gpuService = gpuService;
    }

    // =====================================================
    // 01 - PROCESAMIENTO PRINCIPAL
    // =====================================================

    public Mono<ProcessingJobResponse> process(
            UUID userId,
            String originalName,
            MediaType contentType,
            byte[] imageBytes,
            String filter,
            Double opacity,
            Double logoWidth
    ) {

        Objects.requireNonNull(
                userId,
                "Usuario autenticado obligatorio"
        );

        UUID jobId = UUID.randomUUID();

        UUID imageId = UUID.randomUUID();

        AtomicBoolean pendingAttempted =
                new AtomicBoolean(false);

        LOGGER.info(
                "event=REQUEST_RECEIVED job_id={} user_id={}",
                jobId,
                userId
        );

        return admission.execute(

                jobId,

                () -> Mono.fromCallable(() -> {

                    ValidatedFilter validatedFilter =
                            filterValidator.validate(
                                    filter,
                                    opacity,
                                    logoWidth
                            );

                    ValidatedInputImage validatedImage =
                            imageValidator.validate(
                                    originalName,
                                    contentType,
                                    imageBytes
                            );

                    return new ProcessingInput(
                            validatedImage,
                            validatedFilter
                    );

                })

                .subscribeOn(Schedulers.boundedElastic())

                .flatMap(input -> executeFlow(
                        jobId,
                        userId,
                        imageId,
                        input,
                        pendingAttempted
                ))

                .onErrorResume(error -> handleFailure(
                        jobId,
                        userId,
                        pendingAttempted.get(),
                        error
                ))

        )

        .doOnError(error -> {

            if (error instanceof ProcessingServiceException ex
                    && "SERVICE_BUSY".equals(ex.getCode())) {

                LOGGER.warn(
                        "event=REQUEST_REJECTED job_id={} "
                                + "user_id={} code=SERVICE_BUSY",
                        jobId,
                        userId
                );
            }
        })

        // Una vez iniciado, el flujo no se cancela
        // por la desconexion del consumidor HTTP.
        // Tambien evita repetir el trabajo si se vuelve
        // a suscribir al mismo Mono.

        .cache();
    }

    // =====================================================
    // 02 - FLUJO DE PERSISTENCIA Y PROCESAMIENTO
    // =====================================================

    private Mono<ProcessingJobResponse> executeFlow(
            UUID jobId,
            UUID userId,
            UUID imageId,
            ProcessingInput input,
            AtomicBoolean pendingAttempted
    ) {

        ValidatedInputImage image = input.image();

        ValidatedFilter filter = input.filter();

        return Mono.defer(() -> {

            pendingAttempted.set(true);

            return database.createPendingJob(
                    jobId,
                    userId,
                    filter
            );

        })

        .doOnNext(row -> LOGGER.info(
                "event=JOB_PENDING job_id={} user_id={} "
                        + "filter={} width={} height={}",
                jobId,
                userId,
                filter.filter(),
                image.width(),
                image.height()
        ))

        // Almacenar imagen original.

        .then(Mono.defer(() -> storage.uploadOriginal(
                userId,
                imageId,
                image.extension(),
                image.contentType(),
                image.bytes()
        )))

        // Registrar metadatos de la imagen.

        .flatMap(originalPath -> database.insertImage(
                imageId,
                userId,
                image,
                originalPath
        ))

        // Actualizar estado PROCESSING.

        .then(Mono.defer(() -> database.markProcessing(
                jobId,
                userId,
                imageId
        )))

        .doOnNext(row -> LOGGER.info(
                "event=JOB_PROCESSING job_id={} user_id={} "
                        + "filter={}",
                jobId,
                userId,
                filter.filter()
        ))

        // Consultar la GPU real.

        .then(Mono.defer(gpuClient::info))

        .flatMap(info -> {

            String gpuName = info.gpu();

            if (gpuName == null
                    || gpuName.isBlank()
                    || gpuName.length() > 150) {

                return Mono.error(
                        new ProcessingServiceException(
                                502,
                                "INVALID_GPU_INFO",
                                "Informacion GPU incorrecta",
                                jobId
                        )
                );
            }

            // Ejecutar el kernel CUDA.

            return gpuService.process(
                    jobId,
                    userId,
                    filter.filter(),
                    image.bytes(),
                    image.contentType(),
                    filter.opacity(),
                    filter.logoWidth()
            )

            .map(result -> {

                validateConsistency(
                        jobId,
                        image,
                        filter,
                        result
                );

                return new ProcessingOutput(
                        gpuName,
                        result
                );
            });
        })

        // Almacenar el resultado y persistir las metricas.

        .flatMap(output -> persistSuccess(
                jobId,
                userId,
                imageId,
                filter,
                output
        ))

        .switchIfEmpty(Mono.error(
                new ProcessingServiceException(
                        502,
                        "EMPTY_PROCESSING_RESPONSE",
                        "Procesamiento sin respuesta",
                        jobId
                )
        ));
    }

    // =====================================================
    // 03 - VALIDACION CRUZADA DEL RESULTADO
    // =====================================================

    private void validateConsistency(
            UUID jobId,
            ValidatedInputImage image,
            ValidatedFilter filter,
            ValidatedGpuResult result
    ) {

        var response = result.response();

        var metrics = response.metrics();

        if (!Objects.equals(
                metrics.width(),
                image.width()
        ) || !Objects.equals(
                metrics.height(),
                image.height()
        )) {

            throw new ProcessingServiceException(
                    502,
                    "GPU_DIMENSION_MISMATCH",
                    "Dimensiones del resultado incorrectas",
                    jobId
            );
        }

        if (!filter.filter().equals(response.filter())) {

            throw new ProcessingServiceException(
                    502,
                    "GPU_FILTER_MISMATCH",
                    "Filtro del resultado incorrecto",
                    jobId
            );
        }

        if ("ups".equals(filter.filter())) {

            if (metrics.opacity() == null
                    || !Double.isFinite(metrics.opacity())
                    || Math.abs(
                            metrics.opacity() - filter.opacity()
                    ) > 0.000001) {

                throw new ProcessingServiceException(
                        502,
                        "GPU_PARAMETER_MISMATCH",
                        "Parametros GPU inconsistentes",
                        jobId
                );
            }
        }
    }

    // =====================================================
    // 04 - PERSISTIR RESULTADO EXITOSO
    // =====================================================

    private Mono<ProcessingJobResponse> persistSuccess(
            UUID jobId,
            UUID userId,
            UUID imageId,
            ValidatedFilter filter,
            ProcessingOutput output
    ) {

        ValidatedGpuResult result = output.result();

        var response = result.response();

        var metrics = response.metrics();

        return storage.uploadProcessed(
                userId,
                jobId,
                result.imageBytes()
        )

        .flatMap(outputPath -> database.markSuccess(
                jobId,
                userId,
                result,
                outputPath,
                output.gpuName()
        ))

        .map(row -> {

            LOGGER.info(
                    "event=JOB_SUCCESS job_id={} user_id={} "
                            + "filter={} gpu={} width={} height={} "
                            + "block={} grid={} total_threads={} "
                            + "kernel_ms={} processing_ms={} "
                            + "output_bytes={} status=SUCCESS",
                    jobId,
                    userId,
                    filter.filter(),
                    output.gpuName(),
                    metrics.width(),
                    metrics.height(),
                    metrics.block(),
                    metrics.grid(),
                    metrics.totalThreads(),
                    metrics.kernelMs(),
                    metrics.processingMs(),
                    response.outputBytes()
            );

            return new ProcessingJobResponse(
                    jobId,
                    userId,
                    imageId,
                    filter.filter(),
                    "SUCCESS",
                    output.gpuName(),
                    metrics,
                    response.outputBytes(),
                    response.sha256(),
                    "/api/v1/jobs/" + jobId + "/result"
            );
        });
    }

    // =====================================================
    // 05 - GESTION DE ERRORES
    // =====================================================

    private Mono<ProcessingJobResponse> handleFailure(
            UUID jobId,
            UUID userId,
            boolean pendingAttempted,
            Throwable error
    ) {

        ProcessingServiceException failure =
                normalizeError(jobId, error);

        int httpStatus = failure.getHttpStatus();

        boolean rejected =
                httpStatus >= 400 && httpStatus < 500;

        String status =
                rejected ? "REJECTED" : "FAILED";

        LOGGER.warn(
                "event=JOB_ERROR job_id={} user_id={} "
                        + "status={} code={} http_status={} "
                        + "pending_attempted={}",
                jobId,
                userId,
                status,
                failure.getCode(),
                httpStatus,
                pendingAttempted
        );

        // Las entradas invalidas anteriores a PENDING
        // se registran en logs, no en processing_jobs.

        if (!pendingAttempted) {

            return Mono.error(failure);
        }

        // Se intenta registrar el estado terminal.
        // Si PENDING no llego a crearse o SUCCESS ya fue
        // confirmado remotamente, PostgreSQL impedira
        // una transicion incorrecta.

        return Mono.defer(() -> {

            if (rejected) {

                return database.markRejected(
                        jobId,
                        userId,
                        failure.getCode(),
                        failure.getMessage()
                );
            }

            return database.markFailed(
                    jobId,
                    userId,
                    failure.getCode(),
                    failure.getMessage()
            );
        })

        .doOnNext(row -> LOGGER.info(
                "event=TERMINAL_STATE_SAVED "
                        + "job_id={} user_id={} status={}",
                jobId,
                userId,
                row.status()
        ))

        .onErrorResume(persistenceError -> {

            LOGGER.error(
                    "event=TERMINAL_STATE_UNCONFIRMED "
                            + "job_id={} user_id={} "
                            + "requested_status={} error_type={}",
                    jobId,
                    userId,
                    status,
                    persistenceError.getClass().getSimpleName()
            );

            return Mono.empty();
        })

        .then(Mono.<ProcessingJobResponse>error(failure));
    }

    // =====================================================
    // 06 - NORMALIZACION SEGURA DE ERRORES
    // =====================================================

    private ProcessingServiceException normalizeError(
            UUID jobId,
            Throwable error
    ) {

        if (error instanceof ProcessingServiceException ex) {

            return ex;
        }

        if (error instanceof InputValidationException ex) {

            return new ProcessingServiceException(
                    ex.getHttpStatus(),
                    safeCode(ex.getCode()),
                    "Imagen o parametros no permitidos",
                    jobId
            );
        }

        if (error instanceof GpuServiceException ex) {

            return new ProcessingServiceException(
                    ex.getHttpStatus(),
                    safeCode(ex.getCode()),
                    "No se pudo completar el procesamiento GPU",
                    jobId
            );
        }

        if (error instanceof SupabaseServiceException ex) {

            int status = ex.getHttpStatus();

            // Un conflicto interno de persistencia no
            // representa una entrada invalida del usuario.

            if (status < 500) {
                status = 502;
            }

            return new ProcessingServiceException(
                    status,
                    safeCode(ex.getCode()),
                    "No se pudo completar la persistencia",
                    jobId
            );
        }

        return new ProcessingServiceException(
                500,
                "PROCESSING_ERROR",
                "Error interno de procesamiento",
                jobId
        );
    }

    private String safeCode(String code) {

        if (code != null
                && code.matches("[A-Z0-9_]{1,80}")) {

            return code;
        }

        return "PROCESSING_ERROR";
    }

    // =====================================================
    // 07 - MODELOS INTERNOS
    // =====================================================

    private record ProcessingInput(
            ValidatedInputImage image,
            ValidatedFilter filter
    ) {
    }

    private record ProcessingOutput(
            String gpuName,
            ValidatedGpuResult result
    ) {
    }
}
