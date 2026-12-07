
package ec.edu.ups.upsglam.client;

import ec.edu.ups.upsglam.config.HttpProperties;
import ec.edu.ups.upsglam.dto.DatabaseRowResponse;
import ec.edu.ups.upsglam.dto.GpuMetricsResponse;
import ec.edu.ups.upsglam.dto.GpuProcessingResponse;
import ec.edu.ups.upsglam.exception.SupabaseServiceException;
import ec.edu.ups.upsglam.model.ValidatedInputImage;
import ec.edu.ups.upsglam.model.ValidatedFilter;
import ec.edu.ups.upsglam.model.ValidatedGpuResult;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Component
public class SupabaseDatabaseClient {

    private static final String IMAGES =
            "/rest/v1/images";

    private static final String JOBS =
            "/rest/v1/processing_jobs";

    private static final Set<String> FILTERS = Set.of(
            "mean",
            "sharpen",
            "laplacian",
            "gaussian",
            "sepia",
            "ups"
    );

    private static final ParameterizedTypeReference<
            List<DatabaseRowResponse>> ROW_TYPE =
            new ParameterizedTypeReference<>() {};

    private final WebClient webClient;

    private final HttpProperties httpProperties;

    public SupabaseDatabaseClient(

            @Qualifier("supabaseAdminWebClient")
            WebClient webClient,

            HttpProperties httpProperties

    ) {

        this.webClient = webClient;
        this.httpProperties = httpProperties;
    }

    // =====================================================
    // 01 - CREAR SOLICITUD PENDING
    // =====================================================

    public Mono<DatabaseRowResponse> createPendingJob(

            UUID jobId,

            UUID userId,

            ValidatedFilter filter

    ) {

        return Mono.defer(() -> {

            validateIds(jobId, userId);

            Objects.requireNonNull(filter);

            if (!FILTERS.contains(filter.filter())) {

                return Mono.error(
                        new IllegalArgumentException(
                                "Filtro no permitido"
                        )
                );
            }

            Map<String, Object> parameters =
                    new LinkedHashMap<>();

            if ("ups".equals(filter.filter())) {

                parameters.put(
                        "opacity",
                        filter.opacity()
                );

                parameters.put(
                        "logo_width",
                        filter.logoWidth()
                );
            }

            Map<String, Object> body =
                    new LinkedHashMap<>();

            body.put("id", jobId);

            body.put("user_id", userId);

            body.put("filter", filter.filter());

            body.put("status", "PENDING");

            body.put("parameters", parameters);

            return insert(

                    JOBS,

                    body,

                    jobId,

                    userId,

                    "PENDING"
            );
        });
    }

    // =====================================================
    // 02 - REGISTRAR IMAGEN ORIGINAL
    // =====================================================

    public Mono<DatabaseRowResponse> insertImage(

            UUID imageId,

            UUID userId,

            ValidatedInputImage image,

            String storagePath

    ) {

        return Mono.defer(() -> {

            validateIds(imageId, userId);

            Objects.requireNonNull(image);

            if (!"jpg".equals(image.extension())
                    && !"png".equals(image.extension())) {

                return Mono.error(
                        new IllegalArgumentException(
                                "Extension no permitida"
                        )
                );
            }

            String expectedPath =
                    userId + "/"
                    + imageId + "/original."
                    + image.extension();

            if (!expectedPath.equals(storagePath)) {

                return Mono.error(
                        new IllegalArgumentException(
                                "Ruta original incorrecta"
                        )
                );
            }

            Map<String, Object> body =
                    new LinkedHashMap<>();

            body.put("id", imageId);

            body.put("user_id", userId);

            body.put(
                    "original_name",
                    image.originalName()
            );

            body.put("storage_path", storagePath);

            body.put(
                    "content_type",
                    image.contentType().toString()
            );

            body.put("size_bytes", image.sizeBytes());

            body.put("width", image.width());

            body.put("height", image.height());

            body.put("sha256", image.sha256());

            return insert(

                    IMAGES,

                    body,

                    imageId,

                    userId,

                    null
            );
        });
    }

    // =====================================================
    // 03 - CAMBIAR A PROCESSING
    // =====================================================

    public Mono<DatabaseRowResponse> markProcessing(

            UUID jobId,

            UUID userId,

            UUID imageId

    ) {

        return Mono.defer(() -> {

            validateIds(jobId, userId);

            Objects.requireNonNull(imageId);

            Map<String, Object> body =
                    new LinkedHashMap<>();

            body.put("image_id", imageId);

            body.put("status", "PROCESSING");

            return updateJob(

                    jobId,

                    userId,

                    "eq.PENDING",

                    body,

                    "PROCESSING"
            );
        });
    }

    // =====================================================
    // 04 - REGISTRAR RESULTADO EXITOSO
    // =====================================================

    public Mono<DatabaseRowResponse> markSuccess(

            UUID jobId,

            UUID userId,

            ValidatedGpuResult result,

            String outputPath,

            String gpuName

    ) {

        return Mono.defer(() -> {

            validateIds(jobId, userId);

            Objects.requireNonNull(result);

            GpuProcessingResponse response =
                    result.response();

            GpuMetricsResponse metrics =
                    response.metrics();

            if (!jobId.equals(response.requestId())
                    || !userId.equals(response.userId())
                    || !"SUCCESS".equals(response.status())) {

                return Mono.error(
                        new IllegalArgumentException(
                                "Identidad del resultado incorrecta"
                        )
                );
            }

            String expectedPath =
                    userId + "/"
                    + jobId + "/result.png";

            if (!expectedPath.equals(outputPath)) {

                return Mono.error(
                        new IllegalArgumentException(
                                "Ruta del resultado incorrecta"
                        )
                );
            }

            if (gpuName == null
                    || gpuName.isBlank()
                    || gpuName.length() > 150) {

                return Mono.error(
                        new IllegalArgumentException(
                                "Nombre GPU invalido"
                        )
                );
            }

            Map<String, Object> body =
                    new LinkedHashMap<>();

            body.put("status", "SUCCESS");

            body.put("width", metrics.width());

            body.put("height", metrics.height());

            body.put("block_x", metrics.block().get(0));

            body.put("block_y", metrics.block().get(1));

            body.put("block_z", metrics.block().get(2));

            body.put("grid_x", metrics.grid().get(0));

            body.put("grid_y", metrics.grid().get(1));

            body.put("grid_z", metrics.grid().get(2));

            body.put(
                    "total_threads",
                    metrics.totalThreads()
            );

            body.put("kernel_ms", metrics.kernelMs());

            body.put(
                    "processing_ms",
                    metrics.processingMs()
            );

            body.put("gpu_name", gpuName);

            body.put("output_path", outputPath);

            body.put(
                    "output_bytes",
                    response.outputBytes()
            );

            body.put(
                    "output_sha256",
                    response.sha256()
            );

            body.put("error_code", null);

            body.put("error_message", null);

            return updateJob(

                    jobId,

                    userId,

                    "eq.PROCESSING",

                    body,

                    "SUCCESS"
            );
        });
    }

    // =====================================================
    // 05 - REGISTRAR ERROR
    // =====================================================

    public Mono<DatabaseRowResponse> markFailed(

            UUID jobId,

            UUID userId,

            String errorCode,

            String errorMessage

    ) {

        return markTerminalError(

                jobId,

                userId,

                "FAILED",

                errorCode,

                errorMessage
        );
    }

    // =====================================================
    // 06 - REGISTRAR RECHAZO
    // =====================================================

    public Mono<DatabaseRowResponse> markRejected(

            UUID jobId,

            UUID userId,

            String errorCode,

            String errorMessage

    ) {

        return markTerminalError(

                jobId,

                userId,

                "REJECTED",

                errorCode,

                errorMessage
        );
    }

    private Mono<DatabaseRowResponse> markTerminalError(

            UUID jobId,

            UUID userId,

            String status,

            String errorCode,

            String errorMessage

    ) {

        return Mono.defer(() -> {

            validateIds(jobId, userId);

            if (errorCode == null
                    || !errorCode.matches(
                            "[A-Z0-9_]{1,80}"
                    )) {

                return Mono.error(
                        new IllegalArgumentException(
                                "Codigo de error invalido"
                        )
                );
            }

            String safeMessage =
                    errorMessage == null
                            ? "Operacion no completada"
                            : errorMessage;

            if (safeMessage.length() > 500) {

                safeMessage =
                        safeMessage.substring(0, 500);
            }

            Map<String, Object> body =
                    new LinkedHashMap<>();

            body.put("status", status);

            body.put("error_code", errorCode);

            body.put("error_message", safeMessage);

            return updateJob(

                    jobId,

                    userId,

                    "in.(PENDING,PROCESSING)",

                    body,

                    status
            );
        });
    }

    // =====================================================
    // OPERACIONES HTTP INTERNAS
    // =====================================================

    private Mono<DatabaseRowResponse> insert(

            String endpoint,

            Map<String, Object> body,

            UUID id,

            UUID userId,

            String expectedStatus

    ) {

        Mono<List<DatabaseRowResponse>> request =
                webClient.post()

                        .uri(uriBuilder -> {

                            uriBuilder.path(endpoint);

                            uriBuilder.queryParam(

                                    "select",

                                    expectedStatus == null
                                            ? "id,user_id"
                                            : "id,user_id,status"
                            );

                            return uriBuilder.build();
                        })

                        .contentType(
                                MediaType.APPLICATION_JSON
                        )

                        .header(
                                "Prefer",
                                "return=representation"
                        )

                        .bodyValue(body)

                        .exchangeToMono(this::decode);

        return execute(
                request,
                id,
                userId,
                expectedStatus
        );
    }

    private Mono<DatabaseRowResponse> updateJob(

            UUID jobId,

            UUID userId,

            String currentStatus,

            Map<String, Object> body,

            String expectedStatus

    ) {

        Mono<List<DatabaseRowResponse>> request =
                webClient.patch()

                        .uri(uriBuilder -> uriBuilder

                                .path(JOBS)

                                .queryParam(
                                        "id",
                                        "eq." + jobId
                                )

                                .queryParam(
                                        "user_id",
                                        "eq." + userId
                                )

                                .queryParam(
                                        "status",
                                        currentStatus
                                )

                                .queryParam(
                                        "select",
                                        "id,user_id,status"
                                )

                                .build()
                        )

                        .contentType(
                                MediaType.APPLICATION_JSON
                        )

                        .header(
                                "Prefer",
                                "return=representation"
                        )

                        .bodyValue(body)

                        .exchangeToMono(this::decode);

        return execute(

                request,

                jobId,

                userId,

                expectedStatus
        );
    }

    private Mono<List<DatabaseRowResponse>> decode(

            ClientResponse response

    ) {

        if (response.statusCode().is2xxSuccessful()) {

            return response.bodyToMono(ROW_TYPE);
        }

        int status =
                response.statusCode().value();

        return response.releaseBody()

                .then(Mono.error(

                        new SupabaseServiceException(

                                status == 429 || status >= 500
                                        ? 503
                                        : 502,

                                "DATABASE_HTTP_" + status,

                                "Operacion de base de datos no completada"
                        )
                ));
    }

    private Mono<DatabaseRowResponse> execute(

            Mono<List<DatabaseRowResponse>> request,

            UUID expectedId,

            UUID expectedUserId,

            String expectedStatus

    ) {

        return request

                .timeout(
                        Duration.ofSeconds(
                                httpProperties
                                        .supabaseTimeoutSeconds()
                        )
                )

                .switchIfEmpty(

                        Mono.error(
                                invalidResponse()
                        )
                )

                .map(rows -> {

                    if (rows.isEmpty()) {

                        throw new SupabaseServiceException(

                                409,

                                "DATABASE_STATE_CONFLICT",

                                "Registro inexistente o estado incompatible"
                        );
                    }

                    if (rows.size() != 1) {

                        throw invalidResponse();
                    }

                    DatabaseRowResponse row =
                            rows.getFirst();

                    if (!expectedId.equals(row.id())
                            || !expectedUserId.equals(
                                    row.userId()
                            )
                            || (expectedStatus != null
                                && !expectedStatus.equals(
                                        row.status()
                                ))) {

                        throw invalidResponse();
                    }

                    return row;
                })

                .onErrorMap(

                        error -> !(error
                                instanceof SupabaseServiceException),

                        error -> new SupabaseServiceException(

                                503,

                                "DATABASE_UNAVAILABLE",

                                "Servicio de base de datos no disponible"
                        )
                );
    }

    private void validateIds(
            UUID id,
            UUID userId
    ) {

        Objects.requireNonNull(id);

        Objects.requireNonNull(userId);
    }

    private SupabaseServiceException invalidResponse() {

        return new SupabaseServiceException(

                502,

                "INVALID_DATABASE_RESPONSE",

                "Respuesta de base de datos incorrecta"
        );
    }
}
