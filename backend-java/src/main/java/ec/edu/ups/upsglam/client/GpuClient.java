
package ec.edu.ups.upsglam.client;

import ec.edu.ups.upsglam.config.HttpProperties;
import ec.edu.ups.upsglam.config.ProcessingProperties;

import ec.edu.ups.upsglam.dto.GpuHealthResponse;
import ec.edu.ups.upsglam.dto.GpuInfoResponse;
import ec.edu.ups.upsglam.dto.GpuFiltersResponse;
import ec.edu.ups.upsglam.dto.GpuProcessingResponse;
import ec.edu.ups.upsglam.dto.GpuErrorResponse;

import ec.edu.ups.upsglam.exception.GpuServiceException;

import org.springframework.beans.factory.annotation.Qualifier;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.buffer.DataBufferLimitException;

import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;

import org.springframework.stereotype.Component;

import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

@Component
public class GpuClient {

    private static final Set<String> SUPPORTED_FILTERS =
            Set.of(
                    "mean",
                    "sharpen",
                    "laplacian",
                    "gaussian",
                    "sepia",
                    "ups"
            );

    private final WebClient webClient;

    private final HttpProperties httpProperties;

    private final ProcessingProperties processingProperties;

    public GpuClient(

            @Qualifier("gpuWebClient")
            WebClient webClient,

            HttpProperties httpProperties,

            ProcessingProperties processingProperties

    ) {

        this.webClient = webClient;

        this.httpProperties = httpProperties;

        this.processingProperties = processingProperties;
    }

    // =====================================================
    // DISPONIBILIDAD DEL SERVICIO GPU
    // =====================================================

    public Mono<GpuHealthResponse> health() {

        return execute(

                webClient.get()

                        .uri("/health")

                        .exchangeToMono(response ->
                                decode(
                                        response,
                                        GpuHealthResponse.class
                                )
                        )
        );
    }

    // =====================================================
    // INFORMACION DE LA GPU
    // =====================================================

    public Mono<GpuInfoResponse> info() {

        return execute(

                webClient.get()

                        .uri("/api/v1/gpu/info")

                        .exchangeToMono(response ->
                                decode(
                                        response,
                                        GpuInfoResponse.class
                                )
                        )
        );
    }

    // =====================================================
    // FILTROS DISPONIBLES
    // =====================================================

    public Mono<GpuFiltersResponse> filters() {

        return execute(

                webClient.get()

                        .uri("/api/v1/filters")

                        .exchangeToMono(response ->
                                decode(
                                        response,
                                        GpuFiltersResponse.class
                                )
                        )
        );
    }

    // =====================================================
    // PROCESAMIENTO DE IMAGENES MEDIANTE CUDA
    // =====================================================

    public Mono<GpuProcessingResponse> process(

            UUID requestId,

            UUID userId,

            String filter,

            byte[] image,

            MediaType contentType,

            Double opacity,

            Double logoWidth

    ) {

        return Mono.defer(() -> {

            validateRequest(
                    requestId,
                    userId,
                    filter,
                    image,
                    contentType,
                    opacity,
                    logoWidth
            );

            String filename =
                    MediaType.IMAGE_PNG.equals(contentType)
                            ? "image.png"
                            : "image.jpg";

            ByteArrayResource resource =
                    new ByteArrayResource(image) {

                        @Override
                        public String getFilename() {
                            return filename;
                        }
                    };

            MultipartBodyBuilder multipart =
                    new MultipartBodyBuilder();

            multipart.part("image", resource)
                    .filename(filename)
                    .contentType(contentType);

            multipart.part(
                    "request_id",
                    requestId.toString()
            );

            multipart.part(
                    "user_id",
                    userId.toString()
            );

            multipart.part("filter", filter);

            if (opacity != null) {

                multipart.part(
                        "opacity",
                        opacity.toString()
                );
            }

            if (logoWidth != null) {

                multipart.part(
                        "logo_width",
                        logoWidth.toString()
                );
            }

            return execute(

                    webClient.post()

                            .uri("/api/v1/process")

                            .contentType(
                                    MediaType.MULTIPART_FORM_DATA
                            )

                            .body(
                                    BodyInserters.fromMultipartData(
                                            multipart.build()
                                    )
                            )

                            .exchangeToMono(response ->
                                    decode(
                                            response,
                                            GpuProcessingResponse.class
                                    )
                            )

            ).map(response -> {

                validateIdentity(
                        response,
                        requestId,
                        userId,
                        filter
                );

                return response;
            });
        });
    }

    // =====================================================
    // VALIDACION DE SOLICITUD
    // =====================================================

    private void validateRequest(

            UUID requestId,

            UUID userId,

            String filter,

            byte[] image,

            MediaType contentType,

            Double opacity,

            Double logoWidth

    ) {

        if (requestId == null || userId == null) {

            throw new GpuServiceException(
                    400,
                    "INVALID_IDENTITY",
                    "Identificadores requeridos"
            );
        }

        if (filter == null
                || !SUPPORTED_FILTERS.contains(filter)) {

            throw new GpuServiceException(
                    422,
                    "INVALID_FILTER",
                    "Filtro no permitido"
            );
        }

        if (image == null || image.length == 0) {

            throw new GpuServiceException(
                    400,
                    "EMPTY_IMAGE",
                    "Imagen requerida"
            );
        }

        if (image.length >
                processingProperties.maxFileBytes()) {

            throw new GpuServiceException(
                    413,
                    "FILE_TOO_LARGE",
                    "Imagen supera el limite permitido"
            );
        }

        if (!MediaType.IMAGE_JPEG.equals(contentType)
                && !MediaType.IMAGE_PNG.equals(contentType)) {

            throw new GpuServiceException(
                    415,
                    "INVALID_CONTENT_TYPE",
                    "Solo se permiten imagenes JPEG y PNG"
            );
        }

        if (!"ups".equals(filter)
                && (opacity != null || logoWidth != null)) {

            throw new GpuServiceException(
                    400,
                    "INVALID_PARAMETERS",
                    "Parametros exclusivos del filtro UPS"
            );
        }

        if (opacity != null
                && (!Double.isFinite(opacity)
                || opacity < 0.0
                || opacity > 1.0)) {

            throw new GpuServiceException(
                    422,
                    "INVALID_OPACITY",
                    "Opacidad fuera del rango permitido"
            );
        }

        if (logoWidth != null
                && (!Double.isFinite(logoWidth)
                || logoWidth < 0.05
                || logoWidth > 0.50)) {

            throw new GpuServiceException(
                    422,
                    "INVALID_LOGO_WIDTH",
                    "Ancho relativo del logo no permitido"
            );
        }
    }

    // =====================================================
    // CORRELACION ENTRE SOLICITUD Y RESPUESTA
    // =====================================================

    private void validateIdentity(

            GpuProcessingResponse response,

            UUID requestId,

            UUID userId,

            String filter

    ) {

        if (!requestId.equals(response.requestId())

                || !userId.equals(response.userId())

                || !filter.equals(response.filter())

                || !"SUCCESS".equals(response.status())) {

            throw new GpuServiceException(
                    502,
                    "INVALID_GPU_RESPONSE",
                    "Respuesta GPU no coincide con la solicitud"
            );
        }
    }

    // =====================================================
    // DESERIALIZACION DE RESPUESTAS HTTP
    // =====================================================

    private <T> Mono<T> decode(

            ClientResponse response,

            Class<T> responseType

    ) {

        int status = response.statusCode().value();

        if (response.statusCode().is2xxSuccessful()) {

            return response.bodyToMono(responseType)

                    .switchIfEmpty(

                            Mono.error(
                                    new GpuServiceException(
                                            502,
                                            "EMPTY_GPU_RESPONSE",
                                            "Respuesta GPU vacia"
                                    )
                            )
                    );
        }

        return response.bodyToMono(GpuErrorResponse.class)

                .map(error -> {

                    if (error.detail() == null
                            || error.detail().code() == null) {

                        return "GPU_HTTP_ERROR";
                    }

                    return error.detail().code();
                })

                .onErrorReturn("GPU_HTTP_ERROR")

                .defaultIfEmpty("GPU_HTTP_ERROR")

                .flatMap(code ->

                        Mono.error(
                                translateError(status, code)
                        )
                );
    }

    // =====================================================
    // TRADUCCION SEGURA DE ERRORES
    // =====================================================

    private GpuServiceException translateError(

            int status,

            String code

    ) {

        return switch (status) {

            case 400, 413, 415, 422 ->

                    new GpuServiceException(
                            status,
                            code,
                            "Solicitud de procesamiento rechazada"
                    );

            case 429 ->

                    new GpuServiceException(
                            429,
                            "GPU_BUSY",
                            "Servicio GPU ocupado"
                    );

            case 503 ->

                    new GpuServiceException(
                            503,
                            "GPU_NOT_READY",
                            "Servicio GPU no disponible"
                    );

            case 401, 403 ->

                    new GpuServiceException(
                            502,
                            "GPU_INTERNAL_AUTH_ERROR",
                            "Error de autenticacion entre servicios"
                    );

            case 504 ->

                    new GpuServiceException(
                            504,
                            "GPU_TIMEOUT",
                            "Tiempo de procesamiento excedido"
                    );

            default ->

                    new GpuServiceException(
                            502,
                            "GPU_SERVICE_ERROR",
                            "Error del servicio de procesamiento"
                    );
        };
    }

    // =====================================================
    // TIMEOUT Y CONTROL DE ERRORES DE COMUNICACION
    // =====================================================

    private <T> Mono<T> execute(Mono<T> operation) {

        return operation

                .timeout(
                        Duration.ofSeconds(
                                httpProperties.gpuTimeoutSeconds()
                        )
                )

                .onErrorMap(

                        error -> !(error instanceof
                                GpuServiceException),

                        error -> {

                            if (error instanceof TimeoutException) {

                                return new GpuServiceException(
                                        504,
                                        "GPU_TIMEOUT",
                                        "Tiempo de espera GPU excedido"
                                );
                            }

                            if (error instanceof
                                    DataBufferLimitException) {

                                return new GpuServiceException(
                                        502,
                                        "GPU_RESPONSE_TOO_LARGE",
                                        "Respuesta GPU supera el limite"
                                );
                            }

                            if (error instanceof
                                    org.springframework.web.reactive
                                            .function.client
                                            .WebClientRequestException) {

                                return new GpuServiceException(
                                        503,
                                        "GPU_UNAVAILABLE",
                                        "No se pudo conectar al servicio GPU"
                                );
                            }

                            return new GpuServiceException(
                                    502,
                                    "INVALID_GPU_RESPONSE",
                                    "Error al recibir la respuesta GPU"
                            );
                        }
                );
    }
}
