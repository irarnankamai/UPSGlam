
package ec.edu.ups.upsglam.integration;

import ec.edu.ups.upsglam.dto.GpuMetricsResponse;
import ec.edu.ups.upsglam.dto.GpuProcessingResponse;
import ec.edu.ups.upsglam.model.ValidatedGpuResult;
import ec.edu.ups.upsglam.service.GpuProcessingService;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;

import javax.imageio.ImageIO;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE
)
@EnabledIfEnvironmentVariable(
        named = "GPU_INTEGRATION_TESTS",
        matches = "true"
)
class GpuProcessingIntegrationTest {

    @Autowired
    private GpuProcessingService gpuProcessingService;

    private static final Path PROJECT_ROOT =
            Path.of("..")
                    .toAbsolutePath()
                    .normalize();

    private static final Path INPUT_IMAGE =
            PROJECT_ROOT.resolve(
                    "gpu-service/assets/input/original.jpg"
            );

    private static final Path REFERENCE_DIR =
            PROJECT_ROOT.resolve(
                    "gpu-service/assets/output"
            );

    private static final Path EVIDENCE_DIR =
            PROJECT_ROOT.resolve(
                    "evidencias/integracion/java-gpu"
            );

    // Identidades sinteticas para pruebas internas.
    // No se almacenan en Supabase.

    private static final UUID USER_A =
            UUID.randomUUID();

    private static final UUID USER_B =
            UUID.randomUUID();

    private static byte[] originalImage;

    @BeforeAll
    static void prepare() throws Exception {

        assertTrue(
                Files.isRegularFile(INPUT_IMAGE),
                "No existe la imagen original"
        );

        originalImage = Files.readAllBytes(INPUT_IMAGE);

        assertTrue(originalImage.length > 0);

        Files.createDirectories(EVIDENCE_DIR);

        System.out.println(
                "=========================================="
        );

        System.out.println(
                "UPSGlam - Integracion Java CUDA"
        );

        System.out.println(
                "Fecha UTC: " + Instant.now()
        );

        System.out.println(
                "Imagen: " + INPUT_IMAGE.getFileName()
        );

        System.out.println(
                "Bytes originales: " + originalImage.length
        );

        System.out.println(
                "SHA-256 original: " + sha256(originalImage)
        );

        System.out.println(
                "=========================================="
        );
    }

    // =====================================================
    // PRUEBAS REALES DE LOS SEIS FILTROS CUDA
    // =====================================================

    @Test
    void processesMeanFilter() throws Exception {

        executeFilter(
                "mean",
                "01_mean.png",
                USER_A,
                null,
                null
        );
    }

    @Test
    void processesSharpenFilter() throws Exception {

        executeFilter(
                "sharpen",
                "02_sharpen.png",
                USER_A,
                null,
                null
        );
    }

    @Test
    void processesLaplacianFilter() throws Exception {

        executeFilter(
                "laplacian",
                "03_laplaciano.png",
                USER_A,
                null,
                null
        );
    }

    @Test
    void processesGaussianFilter() throws Exception {

        executeFilter(
                "gaussian",
                "04_gaussian.png",
                USER_B,
                null,
                null
        );
    }

    @Test
    void processesSepiaFilter() throws Exception {

        executeFilter(
                "sepia",
                "05_sepia.png",
                USER_B,
                null,
                null
        );
    }

    @Test
    void processesInstitutionalUpsFilter()
            throws Exception {

        executeFilter(
                "ups",
                "06_ups.png",
                USER_B,
                0.85,
                0.25
        );
    }

    // =====================================================
    // EJECUCION Y VALIDACION
    // =====================================================

    private void executeFilter(

            String filter,

            String referenceName,

            UUID userId,

            Double opacity,

            Double logoWidth

    ) throws Exception {

        UUID requestId = UUID.randomUUID();

        // Nombre real del archivo de referencia Laplaciano.
        if ("laplacian".equals(filter)) {
            referenceName = "03_laplacian.png";
        }

        Path referencePath =
                REFERENCE_DIR.resolve(referenceName);

        assertTrue(
                Files.isRegularFile(referencePath),
                "No existe referencia: " + referenceName
        );

        long start = System.nanoTime();

        ValidatedGpuResult result =
                gpuProcessingService.process(

                        requestId,

                        userId,

                        filter,

                        originalImage,

                        MediaType.IMAGE_JPEG,

                        opacity,

                        logoWidth

                ).block(Duration.ofSeconds(180));

        double javaElapsedMs =
                (System.nanoTime() - start)
                        / 1_000_000.0;

        assertNotNull(result);

        GpuProcessingResponse response =
                result.response();

        GpuMetricsResponse metrics =
                response.metrics();

        byte[] processedImage =
                result.imageBytes();

        // Correlacion de identidad.

        assertEquals(requestId, response.requestId());

        assertEquals(userId, response.userId());

        assertEquals(filter, response.filter());

        assertEquals("SUCCESS", response.status());

        assertEquals("image/png", response.contentType());

        // Dimensiones conocidas de la imagen original.

        assertEquals(415, metrics.width().intValue());

        assertEquals(739, metrics.height().intValue());

        // Configuracion CUDA esperada.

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

        // Tiempos reales recibidos del servicio GPU.

        assertTrue(Double.isFinite(metrics.kernelMs()));

        assertTrue(metrics.kernelMs() >= 0.0);

        assertTrue(
                Double.isFinite(metrics.processingMs())
        );

        assertTrue(metrics.processingMs() >= 0.0);

        // Integridad de la imagen procesada.

        assertEquals(
                processedImage.length,
                response.outputBytes().longValue()
        );

        assertEquals(
                sha256(processedImage),
                response.sha256()
        );

        // Comparacion con la referencia previamente validada.

        byte[] reference =
                Files.readAllBytes(referencePath);

        int differentPixels =
                comparePixels(reference, processedImage);

        assertEquals(
                0,
                differentPixels,
                "La imagen difiere de la referencia CUDA"
        );

        // Verificacion adicional del filtro UPS.

        if ("ups".equals(filter)) {

            assertEquals(
                    0.85,
                    metrics.opacity(),
                    0.000001
            );

            assertEquals(
                    103,
                    metrics.logoWidth().intValue()
            );

            assertEquals(
                    31,
                    metrics.logoHeight().intValue()
            );

            assertEquals(
                    304,
                    metrics.offsetX().intValue()
            );

            assertEquals(
                    700,
                    metrics.offsetY().intValue()
            );
        }

        // Guardar imagen real recibida desde Java.

        Path outputPath =
                EVIDENCE_DIR.resolve(referenceName);

        Files.write(outputPath, processedImage);

        boolean identicalHash =
                sha256(reference)
                        .equals(response.sha256());

        // Evidencia individual de cada procesamiento.

        String report = String.format(

                Locale.ROOT,

                """
                request_id=%s
                user_id=%s
                filter=%s
                status=%s
                width=%d
                height=%d
                block_x=%d
                block_y=%d
                block_z=%d
                grid_x=%d
                grid_y=%d
                grid_z=%d
                total_threads=%d
                kernel_ms=%.9f
                processing_ms=%.9f
                java_elapsed_ms=%.9f
                output_bytes=%d
                output_sha256=%s
                reference_sha256=%s
                identical_hash=%s
                different_pixels=%d
                validation=PASS
                """,

                requestId,

                userId,

                filter,

                response.status(),

                metrics.width(),

                metrics.height(),

                metrics.block().get(0),

                metrics.block().get(1),

                metrics.block().get(2),

                metrics.grid().get(0),

                metrics.grid().get(1),

                metrics.grid().get(2),

                metrics.totalThreads(),

                metrics.kernelMs(),

                metrics.processingMs(),

                javaElapsedMs,

                processedImage.length,

                response.sha256(),

                sha256(reference),

                identicalHash,

                differentPixels
        );

        if ("ups".equals(filter)) {

            report += String.format(

                    Locale.ROOT,

                    """
                    logo_width=%d
                    logo_height=%d
                    offset_x=%d
                    offset_y=%d
                    opacity=%.6f
                    """,

                    metrics.logoWidth(),

                    metrics.logoHeight(),

                    metrics.offsetX(),

                    metrics.offsetY(),

                    metrics.opacity()
            );
        }

        Files.writeString(

                EVIDENCE_DIR.resolve(
                        filter + "_metrics.txt"
                ),

                report,

                StandardCharsets.UTF_8
        );

        System.out.println(
                "[PASS] Filtro CUDA: " + filter
        );

        System.out.println(report);
    }

    // =====================================================
    // COMPARACION EXACTA DE PIXELES RGB
    // =====================================================

    private static int comparePixels(

            byte[] expected,

            byte[] actual

    ) throws Exception {

        BufferedImage reference =
                ImageIO.read(
                        new ByteArrayInputStream(expected)
                );

        BufferedImage result =
                ImageIO.read(
                        new ByteArrayInputStream(actual)
                );

        assertNotNull(reference);

        assertNotNull(result);

        try {

            assertEquals(
                    reference.getWidth(),
                    result.getWidth()
            );

            assertEquals(
                    reference.getHeight(),
                    result.getHeight()
            );

            int differentPixels = 0;

            for (int y = 0;
                    y < reference.getHeight();
                    y++) {

                for (int x = 0;
                        x < reference.getWidth();
                        x++) {

                    int expectedRgb =
                            reference.getRGB(x, y);

                    int actualRgb =
                            result.getRGB(x, y);

                    if (expectedRgb != actualRgb) {

                        differentPixels++;
                    }
                }
            }

            return differentPixels;

        } finally {

            reference.flush();

            result.flush();
        }
    }

    // =====================================================
    // CALCULO SHA-256
    // =====================================================

    private static String sha256(byte[] bytes)
            throws Exception {

        return HexFormat.of().formatHex(

                MessageDigest.getInstance("SHA-256")
                        .digest(bytes)
        );
    }
}
