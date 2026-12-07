
package ec.edu.ups.upsglam.client;

import ec.edu.ups.upsglam.config.HttpProperties;
import ec.edu.ups.upsglam.exception.SupabaseServiceException;
import ec.edu.ups.upsglam.model.ValidatedFilter;
import ec.edu.ups.upsglam.model.ValidatedInputImage;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SupabaseDatabaseClientTest {

    private final UUID userId = UUID.randomUUID();

    private final UUID jobId = UUID.randomUUID();

    private final UUID imageId = UUID.randomUUID();

    private final AtomicReference<ClientRequest> captured =
            new AtomicReference<>();

    private SupabaseDatabaseClient client(

            HttpStatus status,

            String body

    ) {

        WebClient webClient = WebClient.builder()

                .baseUrl("http://localhost")

                .exchangeFunction(request -> {

                    captured.set(request);

                    return Mono.just(

                            ClientResponse.create(status)

                                    .header(
                                            HttpHeaders.CONTENT_TYPE,
                                            "application/json"
                                    )

                                    .body(body)

                                    .build()
                    );
                })

                .build();

        return new SupabaseDatabaseClient(

                webClient,

                new HttpProperties(
                        5000,
                        30,
                        120
                )
        );
    }

    private String row(

            UUID id,

            UUID owner,

            String status

    ) {

        return """
                [
                  {
                    "id": "%s",
                    "user_id": "%s",
                    "status": "%s"
                  }
                ]
                """.formatted(id, owner, status);
    }

    private ValidatedFilter gaussian() {

        return new ValidatedFilter(
                "gaussian",
                null,
                null
        );
    }

    // 01 - Crear solicitud PENDING

    @Test
    void createsPendingJob() {

        StepVerifier.create(

                client(
                        HttpStatus.CREATED,
                        row(jobId, userId, "PENDING")
                ).createPendingJob(
                        jobId,
                        userId,
                        gaussian()
                )

        ).assertNext(result -> {

            assertEquals(jobId, result.id());

            assertEquals(userId, result.userId());

            assertEquals("PENDING", result.status());

        }).expectComplete()
          .verify(Duration.ofSeconds(5));

        assertEquals(
                HttpMethod.POST,
                captured.get().method()
        );

        assertEquals(
                "/rest/v1/processing_jobs",
                captured.get().url().getPath()
        );
    }

    // 02 - Filtro desconocido

    @Test
    void rejectsInvalidFilter() {

        StepVerifier.create(

                client(
                        HttpStatus.CREATED,
                        "[]"
                ).createPendingJob(

                        jobId,

                        userId,

                        new ValidatedFilter(
                                "unknown",
                                null,
                                null
                        )
                )

        ).expectError(IllegalArgumentException.class)
          .verify(Duration.ofSeconds(5));

        assertNull(captured.get());
    }

    // 03 - Registrar imagen original

    @Test
    void insertsOriginalImage() {

        ValidatedInputImage image =
                new ValidatedInputImage(

                        "original.png",

                        MediaType.IMAGE_PNG,

                        "png",

                        new byte[]{1, 2, 3},

                        20,

                        20,

                        "a".repeat(64)
                );

        String path =
                userId + "/"
                + imageId + "/original.png";

        StepVerifier.create(

                client(
                        HttpStatus.CREATED,
                        row(imageId, userId, "IGNORED")
                ).insertImage(
                        imageId,
                        userId,
                        image,
                        path
                )

        ).assertNext(result -> {

            assertEquals(imageId, result.id());

            assertEquals(userId, result.userId());

        }).expectComplete()
          .verify(Duration.ofSeconds(5));

        assertEquals(
                "/rest/v1/images",
                captured.get().url().getPath()
        );
    }

    // 04 - Ruta original incorrecta

    @Test
    void rejectsIncorrectOriginalPath() {

        ValidatedInputImage image =
                new ValidatedInputImage(

                        "original.png",

                        MediaType.IMAGE_PNG,

                        "png",

                        new byte[]{1},

                        1,

                        1,

                        "a".repeat(64)
                );

        StepVerifier.create(

                client(
                        HttpStatus.CREATED,
                        "[]"
                ).insertImage(

                        imageId,

                        userId,

                        image,

                        "another-user/original.png"
                )

        ).expectError(IllegalArgumentException.class)
          .verify(Duration.ofSeconds(5));

        assertNull(captured.get());
    }

    // 05 - Cambiar a PROCESSING

    @Test
    void marksProcessing() {

        StepVerifier.create(

                client(
                        HttpStatus.OK,
                        row(jobId, userId, "PROCESSING")
                ).markProcessing(
                        jobId,
                        userId,
                        imageId
                )

        ).assertNext(result -> {

            assertEquals(
                    "PROCESSING",
                    result.status()
            );

        }).expectComplete()
          .verify(Duration.ofSeconds(5));

        assertEquals(
                HttpMethod.PATCH,
                captured.get().method()
        );

        String query =
                captured.get().url().getQuery();

        assertTrue(
                query.contains("id=eq." + jobId)
        );

        assertTrue(
                query.contains("user_id=eq." + userId)
        );

        assertTrue(
                query.contains("status=eq.PENDING")
        );
    }

    // 06 - Registrar FAILED

    @Test
    void marksFailed() {

        StepVerifier.create(

                client(
                        HttpStatus.OK,
                        row(jobId, userId, "FAILED")
                ).markFailed(

                        jobId,

                        userId,

                        "GPU_UNAVAILABLE",

                        "Servicio GPU no disponible"
                )

        ).assertNext(result -> {

            assertEquals("FAILED", result.status());

        }).expectComplete()
          .verify(Duration.ofSeconds(5));
    }

    // 07 - Registrar REJECTED

    @Test
    void marksRejected() {

        StepVerifier.create(

                client(
                        HttpStatus.OK,
                        row(jobId, userId, "REJECTED")
                ).markRejected(

                        jobId,

                        userId,

                        "INVALID_IMAGE",

                        "Imagen invalida"
                )

        ).assertNext(result -> {

            assertEquals("REJECTED", result.status());

        }).expectComplete()
          .verify(Duration.ofSeconds(5));
    }

    // 08 - Codigo de error invalido

    @Test
    void rejectsInvalidErrorCode() {

        StepVerifier.create(

                client(
                        HttpStatus.OK,
                        "[]"
                ).markFailed(

                        jobId,

                        userId,

                        "",

                        "Error"
                )

        ).expectError(IllegalArgumentException.class)
          .verify(Duration.ofSeconds(5));

        assertNull(captured.get());
    }

    // 09 - Ningun registro actualizado

    @Test
    void rejectsEmptyRows() {

        StepVerifier.create(

                client(
                        HttpStatus.OK,
                        "[]"
                ).markProcessing(
                        jobId,
                        userId,
                        imageId
                )

        ).expectErrorSatisfies(error -> {

            SupabaseServiceException exception =
                    assertInstanceOf(
                            SupabaseServiceException.class,
                            error
                    );

            assertEquals(
                    409,
                    exception.getHttpStatus()
            );

            assertEquals(
                    "DATABASE_STATE_CONFLICT",
                    exception.getCode()
            );

        }).verify(Duration.ofSeconds(5));
    }

    // 10 - Identificador incorrecto

    @Test
    void rejectsIncorrectId() {

        StepVerifier.create(

                client(
                        HttpStatus.CREATED,
                        row(
                                UUID.randomUUID(),
                                userId,
                                "PENDING"
                        )
                ).createPendingJob(
                        jobId,
                        userId,
                        gaussian()
                )

        ).expectErrorSatisfies(error -> {

            SupabaseServiceException exception =
                    assertInstanceOf(
                            SupabaseServiceException.class,
                            error
                    );

            assertEquals(
                    "INVALID_DATABASE_RESPONSE",
                    exception.getCode()
            );

        }).verify(Duration.ofSeconds(5));
    }

    // 11 - Usuario incorrecto

    @Test
    void rejectsIncorrectOwner() {

        StepVerifier.create(

                client(
                        HttpStatus.CREATED,
                        row(
                                jobId,
                                UUID.randomUUID(),
                                "PENDING"
                        )
                ).createPendingJob(
                        jobId,
                        userId,
                        gaussian()
                )

        ).expectErrorSatisfies(error -> {

            SupabaseServiceException exception =
                    assertInstanceOf(
                            SupabaseServiceException.class,
                            error
                    );

            assertEquals(
                    "INVALID_DATABASE_RESPONSE",
                    exception.getCode()
            );

        }).verify(Duration.ofSeconds(5));
    }

    // 12 - Estado incorrecto

    @Test
    void rejectsIncorrectStatus() {

        StepVerifier.create(

                client(
                        HttpStatus.CREATED,
                        row(jobId, userId, "SUCCESS")
                ).createPendingJob(
                        jobId,
                        userId,
                        gaussian()
                )

        ).expectErrorSatisfies(error -> {

            SupabaseServiceException exception =
                    assertInstanceOf(
                            SupabaseServiceException.class,
                            error
                    );

            assertEquals(
                    "INVALID_DATABASE_RESPONSE",
                    exception.getCode()
            );

        }).verify(Duration.ofSeconds(5));
    }

    // 13 - Base de datos no disponible

    @Test
    void handlesDatabaseUnavailable() {

        StepVerifier.create(

                client(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "{}"
                ).createPendingJob(
                        jobId,
                        userId,
                        gaussian()
                )

        ).expectErrorSatisfies(error -> {

            SupabaseServiceException exception =
                    assertInstanceOf(
                            SupabaseServiceException.class,
                            error
                    );

            assertEquals(
                    503,
                    exception.getHttpStatus()
            );

            assertEquals(
                    "DATABASE_HTTP_503",
                    exception.getCode()
            );

        }).verify(Duration.ofSeconds(5));
    }

    // 14 - Error de autorizacion administrativa

    @Test
    void handlesDatabaseForbidden() {

        StepVerifier.create(

                client(
                        HttpStatus.FORBIDDEN,
                        "{}"
                ).createPendingJob(
                        jobId,
                        userId,
                        gaussian()
                )

        ).expectErrorSatisfies(error -> {

            SupabaseServiceException exception =
                    assertInstanceOf(
                            SupabaseServiceException.class,
                            error
                    );

            assertEquals(
                    502,
                    exception.getHttpStatus()
            );

            assertEquals(
                    "DATABASE_HTTP_403",
                    exception.getCode()
            );

        }).verify(Duration.ofSeconds(5));
    }

    // 15 - Respuesta JSON invalida

    @Test
    void rejectsInvalidJson() {

        StepVerifier.create(

                client(
                        HttpStatus.CREATED,
                        "invalid-json"
                ).createPendingJob(
                        jobId,
                        userId,
                        gaussian()
                )

        ).expectError(
                SupabaseServiceException.class
        ).verify(Duration.ofSeconds(5));
    }
}
