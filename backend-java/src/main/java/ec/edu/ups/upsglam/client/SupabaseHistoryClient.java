package ec.edu.ups.upsglam.client;

import ec.edu.ups.upsglam.config.HttpProperties;
import ec.edu.ups.upsglam.config.ProcessingProperties;
import ec.edu.ups.upsglam.dto.JobHistoryResponse;
import ec.edu.ups.upsglam.dto.DownloadAuthorizationResponse;
import ec.edu.ups.upsglam.exception.SupabaseServiceException;
import ec.edu.ups.upsglam.exception.ProcessingServiceException;
import ec.edu.ups.upsglam.exception.InputValidationException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.codec.DecodingException;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Component
public class SupabaseHistoryClient {

    private static final String JOBS =
            "/rest/v1/processing_jobs";

    private static final String AUTHORIZE_DOWNLOAD =
            "/rest/v1/rpc/authorize_processed_download";

    private static final String JOB_FIELDS =
            "id,user_id,image_id,filter,status,"
            + "width,height,"
            + "block_x,block_y,block_z,"
            + "grid_x,grid_y,grid_z,"
            + "total_threads,kernel_ms,processing_ms,"
            + "gpu_name,parameters,"
            + "output_bytes,output_sha256,"
            + "error_code,error_message,"
            + "created_at,started_at,finished_at";

    private static final ParameterizedTypeReference<
            List<JobHistoryResponse>> HISTORY_TYPE =
            new ParameterizedTypeReference<>() {};

    private static final ParameterizedTypeReference<
            List<DownloadAuthorizationResponse>> AUTH_TYPE =
            new ParameterizedTypeReference<>() {};

    private final WebClient webClient;

    private final HttpProperties httpProperties;

    private final ProcessingProperties processingProperties;

    public SupabaseHistoryClient(

            @Qualifier("supabaseAdminWebClient")
            WebClient webClient,

            HttpProperties httpProperties,

            ProcessingProperties processingProperties

    ) {

        this.webClient = webClient;

        this.httpProperties = httpProperties;

        this.processingProperties = processingProperties;
    }

    // =====================================================
    // 01 - HISTORIAL DEL USUARIO AUTENTICADO
    // =====================================================

    public Mono<List<JobHistoryResponse>> findHistory(

            UUID userId,

            int limit,

            int offset

    ) {

        return Mono.defer(() -> {

            Objects.requireNonNull(userId);

            validatePagination(limit, offset);

            Mono<List<JobHistoryResponse>> request =
                    webClient.get()

                            .uri(builder -> builder

                                    .path(JOBS)

                                    .queryParam(
                                            "select",
                                            JOB_FIELDS
                                    )

                                    .queryParam(
                                            "user_id",
                                            "eq." + userId
                                    )

                                    .queryParam(
                                            "order",
                                            "created_at.desc,id.desc"
                                    )

                                    .queryParam("limit", limit)

                                    .queryParam("offset", offset)

                                    .build()
                            )

                            .accept(MediaType.APPLICATION_JSON)

                            .exchangeToMono(response ->
                                    decode(
                                            response,
                                            HISTORY_TYPE
                                    )
                            );

            return execute(request)

                    .map(rows -> {

                        if (rows.size() > limit) {

                            throw invalidResponse();
                        }

                        for (JobHistoryResponse row : rows) {

                            validateOwner(row, userId);
                        }

                        return List.copyOf(rows);
                    });
        });
    }

    // =====================================================
    // 02 - CONSULTAR UN TRABAJO PROPIO
    // =====================================================

    public Mono<JobHistoryResponse> findOwnedJob(

            UUID jobId,

            UUID userId

    ) {

        return Mono.defer(() -> {

            Objects.requireNonNull(jobId);

            Objects.requireNonNull(userId);

            Mono<List<JobHistoryResponse>> request =
                    webClient.get()

                            .uri(builder -> builder

                                    .path(JOBS)

                                    .queryParam(
                                            "select",
                                            JOB_FIELDS
                                    )

                                    .queryParam(
                                            "id",
                                            "eq." + jobId
                                    )

                                    .queryParam(
                                            "user_id",
                                            "eq." + userId
                                    )

                                    .queryParam("limit", 2)

                                    .build()
                            )

                            .accept(MediaType.APPLICATION_JSON)

                            .exchangeToMono(response ->
                                    decode(
                                            response,
                                            HISTORY_TYPE
                                    )
                            );

            return execute(request)

                    .map(rows -> {

                        if (rows.isEmpty()) {

                            throw notFound(jobId);
                        }

                        if (rows.size() != 1) {

                            throw invalidResponse();
                        }

                        JobHistoryResponse row =
                                rows.getFirst();

                        validateOwner(row, userId);

                        if (!jobId.equals(row.id())) {

                            throw invalidResponse();
                        }

                        return row;
                    });
        });
    }

    // =====================================================
    // 03 - AUTORIZAR DESCARGA DEL RESULTADO
    // =====================================================

    public Mono<DownloadAuthorizationResponse>
    authorizeDownload(

            UUID jobId,

            UUID userId

    ) {

        return Mono.defer(() -> {

            Objects.requireNonNull(jobId);

            Objects.requireNonNull(userId);

            Map<String, Object> body = Map.of(

                    "p_job_id", jobId,

                    "p_user_id", userId
            );

            Mono<List<DownloadAuthorizationResponse>>
                    request = webClient.post()

                    .uri(AUTHORIZE_DOWNLOAD)

                    .contentType(MediaType.APPLICATION_JSON)

                    .accept(MediaType.APPLICATION_JSON)

                    .bodyValue(body)

                    .exchangeToMono(response ->
                            decode(response, AUTH_TYPE)
                    );

            return execute(request)

                    .map(rows -> {

                        if (rows.isEmpty()) {

                            throw notFound(jobId);
                        }

                        if (rows.size() != 1) {

                            throw invalidResponse();
                        }

                        DownloadAuthorizationResponse row =
                                rows.getFirst();

                        validateAuthorization(
                                row,
                                jobId,
                                userId
                        );

                        return row;
                    });
        });
    }

    // =====================================================
    // 04 - VALIDAR PROPIETARIO
    // =====================================================

    private void validateOwner(

            JobHistoryResponse row,

            UUID userId

    ) {

        if (row == null

                || row.id() == null

                || !userId.equals(row.userId())

                || row.createdAt() == null

                || row.status() == null

                || row.filter() == null) {

            throw invalidResponse();
        }
    }

    // =====================================================
    // 05 - VALIDAR RESPUESTA DE AUTORIZACION
    // =====================================================

    private void validateAuthorization(

            DownloadAuthorizationResponse row,

            UUID jobId,

            UUID userId

    ) {

        if (row == null

                || !jobId.equals(row.jobId())

                || row.ownerId() == null) {

            throw invalidResponse();
        }

        boolean expectedOwner =
                userId.equals(row.ownerId());

        if (row.isOwner() != expectedOwner) {

            throw invalidResponse();
        }

        if (!row.isOwner() && !row.isPublished()) {

            throw notFound(jobId);
        }

        String expectedPath =
                row.ownerId()
                + "/"
                + jobId
                + "/result.png";

        if (!expectedPath.equals(row.storagePath())

                || !"image/png".equals(row.contentType())

                || row.outputBytes() == null

                || row.outputBytes() <= 0

                || row.outputBytes() >
                        processingProperties.maxOutputBytes()

                || row.outputSha256() == null

                || !row.outputSha256().matches(
                        "[a-f0-9]{64}"
                )) {

            throw invalidResponse();
        }
    }

    // =====================================================
    // 06 - VALIDAR PAGINACION
    // =====================================================

    private void validatePagination(

            int limit,

            int offset

    ) {

        if (limit < 1 || limit > 100 || offset < 0) {

            throw new InputValidationException(

                    400,

                    "INVALID_PAGINATION",

                    "Limit debe estar entre 1 y 100 "
                    + "y offset debe ser mayor o igual a 0"
            );
        }
    }

    // =====================================================
    // 07 - DECODIFICAR RESPUESTA HTTP
    // =====================================================

    private <T> Mono<T> decode(

            ClientResponse response,

            ParameterizedTypeReference<T> type

    ) {

        if (response.statusCode().is2xxSuccessful()) {

            return response.bodyToMono(type);
        }

        int status =
                response.statusCode().value();

        return response.releaseBody()

                .then(Mono.<T>error(

                        new SupabaseServiceException(

                                status == 429 || status >= 500
                                        ? 503
                                        : 502,

                                "DATABASE_HTTP_" + status,

                                "Consulta de base de datos "
                                + "no completada"
                        )
                ));
    }

    // =====================================================
    // 08 - CONTROL DE TIEMPO Y ERRORES
    // =====================================================

    private <T> Mono<T> execute(Mono<T> request) {

        return request

                .timeout(

                        Duration.ofSeconds(

                                httpProperties
                                        .supabaseTimeoutSeconds()
                        )
                )

                .switchIfEmpty(

                        Mono.error(invalidResponse())
                )

                .onErrorMap(

                        error -> !(error
                                instanceof SupabaseServiceException),

                        error -> {

                            if (error instanceof DecodingException

                                    || error instanceof
                                            DataBufferLimitException) {

                                return invalidResponse();
                            }

                            return new SupabaseServiceException(

                                    503,

                                    "DATABASE_UNAVAILABLE",

                                    "Servicio de base de datos "
                                    + "no disponible"
                            );
                        }
                );
    }

    // =====================================================
    // 09 - RESPUESTAS DE ERROR
    // =====================================================

    private SupabaseServiceException invalidResponse() {

        return new SupabaseServiceException(

                502,

                "INVALID_DATABASE_RESPONSE",

                "Respuesta de base de datos incorrecta"
        );
    }

    private ProcessingServiceException notFound(UUID jobId) {

        return new ProcessingServiceException(

                404,

                "JOB_NOT_FOUND",

                "Procesamiento inexistente o no disponible",

                jobId
        );
    }
}