
package ec.edu.ups.upsglam.integration;

import ec.edu.ups.upsglam.client.GpuClient;
import ec.edu.ups.upsglam.client.SupabaseDatabaseClient;
import ec.edu.ups.upsglam.client.SupabaseStorageClient;
import ec.edu.ups.upsglam.dto.DatabaseRowResponse;
import ec.edu.ups.upsglam.exception.SupabaseServiceException;
import ec.edu.ups.upsglam.model.ValidatedFilter;
import ec.edu.ups.upsglam.model.ValidatedGpuResult;
import ec.edu.ups.upsglam.model.ValidatedInputImage;
import ec.edu.ups.upsglam.service.GpuProcessingService;
import ec.edu.ups.upsglam.validation.FilterInputValidator;
import ec.edu.ups.upsglam.validation.ImageInputValidator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Mono;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE
)
@EnabledIfEnvironmentVariable(
        named = "SUPABASE_INTEGRATION_TESTS",
        matches = "true"
)
class SupabasePersistenceIntegrationTest {

    private static final Duration TIMEOUT =
            Duration.ofSeconds(180);

    private static final UUID USER_A = UUID.fromString(
            "431d9f46-6039-4099-b16f-f53f57d99987"
    );

    private static final UUID USER_B = UUID.fromString(
            "7a19f001-84b8-4bb1-bc8f-91b1d6f06759"
    );

    private static final Path ROOT =
            Path.of("..").toAbsolutePath().normalize();

    private static final Path INPUT =
            ROOT.resolve("gpu-service/assets/input/original.jpg");

    private static final Path EVIDENCE =
            ROOT.resolve("evidencias/integracion/java-supabase");

    private static final ParameterizedTypeReference<
            List<Map<String, Object>>> ROWS =
            new ParameterizedTypeReference<>() {};

    @Autowired
    private SupabaseDatabaseClient database;

    @Autowired
    private SupabaseStorageClient storage;

    @Autowired
    private GpuProcessingService gpuService;

    @Autowired
    private GpuClient gpuClient;

    @Autowired
    private ImageInputValidator imageValidator;

    @Autowired
    private FilterInputValidator filterValidator;

    @Autowired
    @Qualifier("supabaseAdminWebClient")
    private WebClient adminClient;

    @Test
    void completePersistenceFlow() throws Exception {

        UUID jobId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID failedJobId = UUID.randomUUID();
        UUID rejectedJobId = UUID.randomUUID();

        List<String> cleanupErrors = new ArrayList<>();

        Files.createDirectories(EVIDENCE);

        System.out.println(
                "=========================================="
        );

        System.out.println(
                "UPSGlam - Integracion Java Supabase CUDA"
        );

        System.out.println("Fecha UTC: " + Instant.now());
        System.out.println("user_id=" + USER_A);
        System.out.println("job_id=" + jobId);
        System.out.println("image_id=" + imageId);
        System.out.println("failed_job_id=" + failedJobId);
        System.out.println("rejected_job_id=" + rejectedJobId);

        System.out.println(
                "=========================================="
        );

        byte[] originalBytes = Files.readAllBytes(INPUT);

        ValidatedInputImage image =
                imageValidator.validate(
                        "original.jpg",
                        MediaType.IMAGE_JPEG,
                        originalBytes
                );

        ValidatedFilter filter =
                filterValidator.validate(
                        "gaussian",
                        null,
                        null
                );

        try {

            // INT-01: Crear solicitud PENDING.

            DatabaseRowResponse pending = await(
                    database.createPendingJob(
                            jobId,
                            USER_A,
                            filter
                    )
            );

            assertEquals(jobId, pending.id());
            assertEquals(USER_A, pending.userId());
            assertEquals("PENDING", pending.status());

            Map<String, Object> pendingRow =
                    readRow("processing_jobs", jobId, USER_A);

            assertEquals("PENDING", pendingRow.get("status"));
            assertNull(pendingRow.get("started_at"));
            assertNull(pendingRow.get("finished_at"));

            pass("INT-01", "Solicitud PENDING registrada");


            // INT-02: Subir imagen original.

            String originalPath = await(
                    storage.uploadOriginal(
                            USER_A,
                            imageId,
                            image.extension(),
                            image.contentType(),
                            image.bytes()
                    )
            );

            assertEquals(
                    storage.originalPath(
                            USER_A,
                            imageId,
                            image.extension()
                    ),
                    originalPath
            );

            byte[] storedOriginal = await(
                    adminClient.get()
                            .uri(
                                    "/storage/v1/object/originals/"
                                            + originalPath
                            )
                            .retrieve()
                            .bodyToMono(byte[].class)
            );

            assertArrayEquals(
                    originalBytes,
                    storedOriginal
            );

            pass("INT-02", "Imagen original almacenada");


            // INT-03: Registrar metadatos.

            DatabaseRowResponse imageRow = await(
                    database.insertImage(
                            imageId,
                            USER_A,
                            image,
                            originalPath
                    )
            );

            assertEquals(imageId, imageRow.id());
            assertEquals(USER_A, imageRow.userId());

            Map<String, Object> storedImage =
                    readRow("images", imageId, USER_A);

            assertEquals(
                    originalPath,
                    storedImage.get("storage_path")
            );

            assertEquals(
                    image.sha256(),
                    storedImage.get("sha256")
            );

            assertEquals(
                    image.sizeBytes(),
                    number(storedImage, "size_bytes").longValue()
            );

            assertEquals(
                    image.width(),
                    number(storedImage, "width").intValue()
            );

            assertEquals(
                    image.height(),
                    number(storedImage, "height").intValue()
            );

            pass("INT-03", "Metadatos originales persistidos");


            // INT-04: Cambiar estado a PROCESSING.

            DatabaseRowResponse processing = await(
                    database.markProcessing(
                            jobId,
                            USER_A,
                            imageId
                    )
            );

            assertEquals(
                    "PROCESSING",
                    processing.status()
            );

            Map<String, Object> processingRow =
                    readRow("processing_jobs", jobId, USER_A);

            assertEquals(
                    imageId.toString(),
                    processingRow.get("image_id")
            );

            assertNotNull(processingRow.get("started_at"));
            assertNull(processingRow.get("finished_at"));

            pass("INT-04", "Estado PROCESSING registrado");


            // INT-05: Ejecutar procesamiento CUDA real.

            String gpuName = await(gpuClient.info()).gpu();

            assertNotNull(gpuName);
            assertFalse(gpuName.isBlank());

            ValidatedGpuResult result = await(
                    gpuService.process(
                            jobId,
                            USER_A,
                            filter.filter(),
                            image.bytes(),
                            image.contentType(),
                            filter.opacity(),
                            filter.logoWidth()
                    )
            );

            assertEquals(
                    jobId,
                    result.response().requestId()
            );

            assertEquals(
                    USER_A,
                    result.response().userId()
            );

            assertEquals(
                    "SUCCESS",
                    result.response().status()
            );

            pass("INT-05", "Kernel CUDA ejecutado en " + gpuName);


            // INT-06: Validar resultado y metricas.

            var metrics = result.response().metrics();

            assertEquals(image.width(), metrics.width());
            assertEquals(image.height(), metrics.height());

            assertEquals(
                    List.of(16, 16, 1),
                    metrics.block()
            );

            assertEquals(
                    List.of(26, 47, 1),
                    metrics.grid()
            );

            assertEquals(
                    312832L,
                    metrics.totalThreads().longValue()
            );

            assertTrue(
                    Double.isFinite(metrics.kernelMs())
            );

            assertTrue(metrics.kernelMs() >= 0);

            assertEquals(
                    result.response().sha256(),
                    sha256(result.imageBytes())
            );

            byte[] reference = Files.readAllBytes(
                    ROOT.resolve(
                            "gpu-service/assets/output/04_gaussian.png"
                    )
            );

            assertArrayEquals(
                    reference,
                    result.imageBytes()
            );

            pass("INT-06", "Resultado y metricas validados");


            // INT-07: Almacenar imagen procesada.

            String outputPath = await(
                    storage.uploadProcessed(
                            USER_A,
                            jobId,
                            result.imageBytes()
                    )
            );

            assertEquals(
                    storage.processedPath(USER_A, jobId),
                    outputPath
            );

            pass("INT-07", "Resultado PNG almacenado");


            // INT-08: Registrar estado SUCCESS.

            DatabaseRowResponse success = await(
                    database.markSuccess(
                            jobId,
                            USER_A,
                            result,
                            outputPath,
                            gpuName
                    )
            );

            assertEquals("SUCCESS", success.status());

            pass("INT-08", "Estado SUCCESS registrado");


            // INT-09: Verificar persistencia real.

            Map<String, Object> saved =
                    readRow("processing_jobs", jobId, USER_A);

            assertEquals("SUCCESS", saved.get("status"));
            assertEquals("gaussian", saved.get("filter"));
            assertEquals(gpuName, saved.get("gpu_name"));
            assertEquals(outputPath, saved.get("output_path"));

            assertEquals(
                    imageId.toString(),
                    saved.get("image_id")
            );

            assertEquals(
                    result.response().sha256(),
                    saved.get("output_sha256")
            );

            assertEquals(
                    result.imageBytes().length,
                    number(saved, "output_bytes").longValue()
            );

            assertEquals(
                    metrics.width().intValue(),
                    number(saved, "width").intValue()
            );

            assertEquals(
                    metrics.height().intValue(),
                    number(saved, "height").intValue()
            );

            assertEquals(
                    metrics.totalThreads().longValue(),
                    number(saved, "total_threads").longValue()
            );

            String[] axes = {"x", "y", "z"};

            for (int i = 0; i < axes.length; i++) {

                assertEquals(
                        metrics.block().get(i).intValue(),
                        number(
                                saved,
                                "block_" + axes[i]
                        ).intValue()
                );

                assertEquals(
                        metrics.grid().get(i).intValue(),
                        number(
                                saved,
                                "grid_" + axes[i]
                        ).intValue()
                );
            }

            assertEquals(
                    metrics.kernelMs(),
                    number(saved, "kernel_ms").doubleValue(),
                    0.000001
            );

            assertEquals(
                    metrics.processingMs(),
                    number(saved, "processing_ms").doubleValue(),
                    0.000001
            );

            assertNotNull(saved.get("created_at"));
            assertNotNull(saved.get("started_at"));
            assertNotNull(saved.get("finished_at"));

            assertNull(saved.get("error_code"));
            assertNull(saved.get("error_message"));

            pass("INT-09", "Metricas CUDA persistidas correctamente");


            // INT-10: Descargar y comprobar integridad.

            byte[] downloaded = await(
                    storage.downloadProcessed(
                            USER_A,
                            jobId
                    )
            );

            assertArrayEquals(
                    result.imageBytes(),
                    downloaded
            );

            assertEquals(
                    result.response().sha256(),
                    sha256(downloaded)
            );

            Files.write(
                    EVIDENCE.resolve("gaussian_result.png"),
                    downloaded
            );

            String report = """
                    project=UPSGlam
                    timestamp=%s
                    job_id=%s
                    user_id=%s
                    image_id=%s
                    filter=gaussian
                    status=SUCCESS
                    gpu_name=%s
                    width=%s
                    height=%s
                    block=%s
                    grid=%s
                    total_threads=%s
                    kernel_ms=%s
                    processing_ms=%s
                    original_sha256=%s
                    output_sha256=%s
                    downloaded_sha256=%s
                    output_bytes=%s
                    original_path=%s
                    output_path=%s
                    validation=PASS
                    """.formatted(
                    Instant.now(),
                    jobId,
                    USER_A,
                    imageId,
                    gpuName,
                    metrics.width(),
                    metrics.height(),
                    metrics.block(),
                    metrics.grid(),
                    metrics.totalThreads(),
                    metrics.kernelMs(),
                    metrics.processingMs(),
                    image.sha256(),
                    result.response().sha256(),
                    sha256(downloaded),
                    downloaded.length,
                    originalPath,
                    outputPath
            );

            Files.writeString(
                    EVIDENCE.resolve("gaussian_persistence.txt"),
                    report
            );

            System.out.println(report);

            pass("INT-10", "Descarga e integridad verificadas");


            // INT-11: Impedir actualizacion con otro propietario.
            // Se utiliza una solicitud PENDING para aislar
            // la comprobacion de propietario.

            await(
                    database.createPendingJob(
                            failedJobId,
                            USER_A,
                            filter
                    )
            );

            SupabaseServiceException ownerError =
                    assertThrows(
                            SupabaseServiceException.class,
                            () -> database.markFailed(
                                    failedJobId,
                                    USER_B,
                                    "TEST_WRONG_OWNER",
                                    "Prueba de propietario incorrecto"
                            ).block(TIMEOUT)
                    );

            assertEquals(
                    "DATABASE_STATE_CONFLICT",
                    ownerError.getCode()
            );

            assertEquals(
                    "PENDING",
                    readRow(
                            "processing_jobs",
                            failedJobId,
                            USER_A
                    ).get("status")
            );

            pass("INT-11", "Propietario incorrecto rechazado");


            // INT-12: Impedir modificar estado terminal.

            SupabaseServiceException terminalError =
                    assertThrows(
                            SupabaseServiceException.class,
                            () -> database.markFailed(
                                    jobId,
                                    USER_A,
                                    "TEST_TERMINAL",
                                    "Prueba de estado terminal"
                            ).block(TIMEOUT)
                    );

            assertEquals(
                    "DATABASE_STATE_CONFLICT",
                    terminalError.getCode()
            );

            assertEquals(
                    "SUCCESS",
                    readRow(
                            "processing_jobs",
                            jobId,
                            USER_A
                    ).get("status")
            );

            pass("INT-12", "Estado terminal protegido");


            // INT-13: Persistir estado FAILED.

            DatabaseRowResponse failed = await(
                    database.markFailed(
                            failedJobId,
                            USER_A,
                            "TEST_GPU_FAILURE",
                            "Fallo simulado para validar persistencia"
                    )
            );

            assertEquals("FAILED", failed.status());

            Map<String, Object> failedRow =
                    readRow(
                            "processing_jobs",
                            failedJobId,
                            USER_A
                    );

            assertEquals(
                    "TEST_GPU_FAILURE",
                    failedRow.get("error_code")
            );

            assertNotNull(failedRow.get("finished_at"));
            assertNull(failedRow.get("kernel_ms"));
            assertNull(failedRow.get("total_threads"));
            assertNull(failedRow.get("output_path"));

            pass("INT-13", "Estado FAILED persistido sin metricas falsas");


            // INT-14: Persistir estado REJECTED.

            await(
                    database.createPendingJob(
                            rejectedJobId,
                            USER_A,
                            filter
                    )
            );

            DatabaseRowResponse rejected = await(
                    database.markRejected(
                            rejectedJobId,
                            USER_A,
                            "TEST_SERVICE_BUSY",
                            "Rechazo simulado para validar persistencia"
                    )
            );

            assertEquals("REJECTED", rejected.status());

            Map<String, Object> rejectedRow =
                    readRow(
                            "processing_jobs",
                            rejectedJobId,
                            USER_A
                    );

            assertEquals(
                    "TEST_SERVICE_BUSY",
                    rejectedRow.get("error_code")
            );

            assertNotNull(rejectedRow.get("finished_at"));
            assertNull(rejectedRow.get("kernel_ms"));
            assertNull(rejectedRow.get("total_threads"));
            assertNull(rejectedRow.get("output_path"));

            pass("INT-14", "Estado REJECTED persistido");

        } finally {

            // INT-15: Limpiar exclusivamente los UUID temporales.
            // Se intenta cada operacion aunque otra falle.

            cleanup(
                    "processed",
                    () -> storage.deleteProcessed(
                            USER_A,
                            jobId
                    ).block(TIMEOUT),
                    cleanupErrors
            );

            cleanup(
                    "original",
                    () -> storage.deleteOriginal(
                            USER_A,
                            imageId,
                            image.extension()
                    ).block(TIMEOUT),
                    cleanupErrors
            );

            for (UUID temporaryJob : List.of(
                    jobId,
                    failedJobId,
                    rejectedJobId
            )) {

                cleanup(
                        "job " + temporaryJob,
                        () -> deleteRow(
                                "processing_jobs",
                                temporaryJob,
                                USER_A
                        ),
                        cleanupErrors
                );
            }

            cleanup(
                    "image " + imageId,
                    () -> deleteRow(
                            "images",
                            imageId,
                            USER_A
                    ),
                    cleanupErrors
            );

            System.out.println(
                    "cleanup_errors=" + cleanupErrors.size()
            );

            if (!cleanupErrors.isEmpty()) {

                System.out.println(
                        "CLEANUP_FAILED: " + cleanupErrors
                );
            }
        }

        assertTrue(
                cleanupErrors.isEmpty(),
                "Limpieza incompleta: " + cleanupErrors
        );

        assertTrue(
                readRows(
                        "processing_jobs",
                        jobId,
                        USER_A
                ).isEmpty()
        );

        assertTrue(
                readRows(
                        "processing_jobs",
                        failedJobId,
                        USER_A
                ).isEmpty()
        );

        assertTrue(
                readRows(
                        "processing_jobs",
                        rejectedJobId,
                        USER_A
                ).isEmpty()
        );

        assertTrue(
                readRows(
                        "images",
                        imageId,
                        USER_A
                ).isEmpty()
        );

        pass("INT-15", "Registros temporales eliminados");

        System.out.println(
                "=========================================="
        );

        System.out.println("Casos aprobados: 15/15");
        System.out.println("Validacion: CORRECTA");

        System.out.println(
                "=========================================="
        );
    }

    private List<Map<String, Object>> readRows(
            String table,
            UUID id,
            UUID userId
    ) {

        validateTable(table);

        return await(
                adminClient.get()
                        .uri(builder -> builder
                                .path("/rest/v1/" + table)
                                .queryParam("id", "eq." + id)
                                .queryParam(
                                        "user_id",
                                        "eq." + userId
                                )
                                .queryParam("select", "*")
                                .build()
                        )
                        .retrieve()
                        .bodyToMono(ROWS)
        );
    }

    private Map<String, Object> readRow(
            String table,
            UUID id,
            UUID userId
    ) {

        List<Map<String, Object>> rows =
                readRows(table, id, userId);

        assertEquals(1, rows.size());

        return rows.getFirst();
    }

    private void deleteRow(
            String table,
            UUID id,
            UUID userId
    ) {

        validateTable(table);

        adminClient.delete()
                .uri(builder -> builder
                        .path("/rest/v1/" + table)
                        .queryParam("id", "eq." + id)
                        .queryParam(
                                "user_id",
                                "eq." + userId
                        )
                        .build()
                )
                .retrieve()
                .toBodilessEntity()
                .block(TIMEOUT);
    }

    private void validateTable(String table) {

        if (!List.of(
                "images",
                "processing_jobs"
        ).contains(table)) {

            throw new IllegalArgumentException(
                    "Tabla no permitida"
            );
        }
    }

    private static Number number(
            Map<String, Object> row,
            String field
    ) {

        Object value = row.get(field);

        assertInstanceOf(
                Number.class,
                value,
                "Campo numerico incorrecto: " + field
        );

        return (Number) value;
    }

    private static <T> T await(Mono<T> operation) {

        T result = operation.block(TIMEOUT);

        assertNotNull(result);

        return result;
    }

    private static String sha256(byte[] bytes)
            throws Exception {

        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(bytes)
        );
    }

    private static void pass(
            String id,
            String message
    ) {

        System.out.println(
                "[PASS] " + id + " - " + message
        );
    }

    private static void cleanup(
            String name,
            Runnable operation,
            List<String> errors
    ) {

        try {

            operation.run();

            System.out.println(
                    "[CLEANUP OK] " + name
            );

        } catch (Exception exception) {

            errors.add(
                    name + ": "
                            + exception.getClass().getSimpleName()
            );

            System.out.println(
                    "[CLEANUP ERROR] " + name
            );
        }
    }
}
