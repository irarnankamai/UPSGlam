
package ec.edu.ups.upsglam.client;

import ec.edu.ups.upsglam.config.HttpProperties;
import ec.edu.ups.upsglam.config.ProcessingProperties;
import ec.edu.ups.upsglam.exception.SupabaseServiceException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

@Component
public class SupabaseStorageClient {

    private static final String ORIGINALS = "originals";

    private static final String PROCESSED = "processed";

    private final WebClient webClient;

    private final HttpProperties httpProperties;

    private final ProcessingProperties processingProperties;

    public SupabaseStorageClient(

            @Qualifier("supabaseAdminWebClient")
            WebClient webClient,

            HttpProperties httpProperties,

            ProcessingProperties processingProperties

    ) {

        this.webClient = webClient;

        this.httpProperties = httpProperties;

        this.processingProperties = processingProperties;
    }

    public String originalPath(

            UUID userId,

            UUID imageId,

            String extension

    ) {

        if (userId == null || imageId == null) {

            throw new IllegalArgumentException(
                    "Identificadores obligatorios"
            );
        }

        if (!"jpg".equals(extension)
                && !"png".equals(extension)) {

            throw new IllegalArgumentException(
                    "Extension no permitida"
            );
        }

        return userId
                + "/"
                + imageId
                + "/original."
                + extension;
    }

    public String processedPath(
            UUID userId,
            UUID jobId
    ) {

        if (userId == null || jobId == null) {

            throw new IllegalArgumentException(
                    "Identificadores obligatorios"
            );
        }

        return userId
                + "/"
                + jobId
                + "/result.png";
    }

    public Mono<String> uploadOriginal(

            UUID userId,

            UUID imageId,

            String extension,

            MediaType contentType,

            byte[] bytes

    ) {

        return Mono.defer(() -> {

            String path = originalPath(
                    userId,
                    imageId,
                    extension
            );

            MediaType expectedType =
                    "jpg".equals(extension)
                            ? MediaType.IMAGE_JPEG
                            : MediaType.IMAGE_PNG;

            if (!expectedType.equals(contentType)) {

                return Mono.error(
                        new IllegalArgumentException(
                                "Tipo MIME incorrecto"
                        )
                );
            }

            validateBytes(
                    bytes,
                    processingProperties.maxFileBytes()
            );

            return upload(
                    ORIGINALS,
                    path,
                    expectedType,
                    bytes
            );
        });
    }

    public Mono<String> uploadProcessed(

            UUID userId,

            UUID jobId,

            byte[] bytes

    ) {

        return Mono.defer(() -> {

            validateBytes(
                    bytes,
                    processingProperties.maxOutputBytes()
            );

            return upload(

                    PROCESSED,

                    processedPath(userId, jobId),

                    MediaType.IMAGE_PNG,

                    bytes
            );
        });
    }

    public Mono<byte[]> downloadProcessed(

            UUID ownerId,

            UUID jobId

    ) {

        return Mono.defer(() -> {

            String path = processedPath(
                    ownerId,
                    jobId
            );

            return webClient.get()

                    .uri(objectUri(PROCESSED, path))

                    .accept(MediaType.IMAGE_PNG)

                    .exchangeToMono(response -> {

                        if (response.statusCode().is2xxSuccessful()) {

                            return response.bodyToMono(
                                    byte[].class
                            );
                        }

                        return response.releaseBody()
                                .then(Mono.<byte[]>error(
                                        storageError(
                                                response.statusCode().value()
                                        )
                                ));
                    })

                    .switchIfEmpty(
                            Mono.error(
                                    new SupabaseServiceException(
                                            502,
                                            "EMPTY_STORAGE_RESPONSE",
                                            "Storage devolvio una respuesta vacia"
                                    )
                            )
                    )

                    .map(bytes -> {

                        validateBytes(
                                bytes,
                                processingProperties.maxOutputBytes()
                        );

                        return bytes;
                    })

                    .timeout(timeout())

                    .onErrorMap(

                            error -> !(error
                                    instanceof SupabaseServiceException),

                            error -> unavailable()
                    );
        });
    }

    public Mono<Void> deleteOriginal(

            UUID userId,

            UUID imageId,

            String extension

    ) {

        return Mono.defer(() -> delete(

                ORIGINALS,

                originalPath(
                        userId,
                        imageId,
                        extension
                )
        ));
    }

    public Mono<Void> deleteProcessed(

            UUID userId,

            UUID jobId

    ) {

        return Mono.defer(() -> delete(

                PROCESSED,

                processedPath(userId, jobId)
        ));
    }

    private Mono<String> upload(

            String bucket,

            String path,

            MediaType contentType,

            byte[] bytes

    ) {

        return webClient.post()

                .uri(objectUri(bucket, path))

                .contentType(contentType)

                .contentLength(bytes.length)

                .header("x-upsert", "false")

                .header("Cache-Control", "no-cache")

                .bodyValue(bytes)

                .exchangeToMono(response -> {

                    if (response.statusCode().is2xxSuccessful()) {

                        return response.releaseBody()
                                .thenReturn(path);
                    }

                    return response.releaseBody()
                            .then(Mono.<String>error(
                                    storageError(
                                            response.statusCode().value()
                                    )
                            ));
                })

                .timeout(timeout())

                .onErrorMap(

                        error -> !(error
                                instanceof SupabaseServiceException),

                        error -> unavailable()
                );
    }

    private Mono<Void> delete(

            String bucket,

            String path

    ) {

        return webClient.delete()

                .uri(objectUri(bucket, path))

                .exchangeToMono(response -> {

                    if (response.statusCode().is2xxSuccessful()
                            || response.statusCode().value() == 404) {

                        return response.releaseBody();
                    }

                    return response.releaseBody()
                            .then(Mono.<Void>error(
                                    storageError(
                                            response.statusCode().value()
                                    )
                            ));
                })

                .timeout(timeout())

                .onErrorMap(

                        error -> !(error
                                instanceof SupabaseServiceException),

                        error -> unavailable()
                );
    }

    private String objectUri(
            String bucket,
            String path
    ) {

        return "/storage/v1/object/"
                + bucket
                + "/"
                + path;
    }

    private void validateBytes(
            byte[] bytes,
            long maximum
    ) {

        if (bytes == null
                || bytes.length == 0
                || bytes.length > maximum) {

            throw new IllegalArgumentException(
                    "Tamano de imagen no permitido"
            );
        }
    }

    private Duration timeout() {

        return Duration.ofSeconds(
                httpProperties.supabaseTimeoutSeconds()
        );
    }

    private SupabaseServiceException storageError(
            int status
    ) {

        return new SupabaseServiceException(

                status == 429 || status >= 500
                        ? 503
                        : 502,

                "STORAGE_HTTP_" + status,

                "No se pudo completar la operacion en Storage"
        );
    }

    private SupabaseServiceException unavailable() {

        return new SupabaseServiceException(

                503,

                "STORAGE_UNAVAILABLE",

                "Servicio de almacenamiento no disponible"
        );
    }
}
