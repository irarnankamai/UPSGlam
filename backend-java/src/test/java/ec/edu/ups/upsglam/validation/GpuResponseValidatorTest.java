
package ec.edu.ups.upsglam.validation;

import ec.edu.ups.upsglam.config.ProcessingProperties;
import ec.edu.ups.upsglam.dto.GpuMetricsResponse;
import ec.edu.ups.upsglam.dto.GpuProcessingResponse;
import ec.edu.ups.upsglam.exception.GpuServiceException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GpuResponseValidatorTest {

    private GpuResponseValidator validator;

    private UUID requestId;

    private UUID userId;

    private byte[] png;

    private String hash;

    @BeforeEach
    void setUp() throws Exception {

        validator = new GpuResponseValidator(

                new ProcessingProperties(
                        20971520L,
                        52428800L,
                        4096,
                        4096,
                        2
                )
        );

        requestId = UUID.randomUUID();

        userId = UUID.randomUUID();

        BufferedImage image =
                new BufferedImage(
                        32,
                        32,
                        BufferedImage.TYPE_INT_RGB
                );

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        ImageIO.write(image, "png", output);

        png = output.toByteArray();

        hash = sha256(png);

        image.flush();
    }

    private String sha256(byte[] bytes)
            throws Exception {

        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(bytes)
        );
    }

    private GpuMetricsResponse metrics(

            String filter,
            long threads,
            double kernelMs,
            int width,
            int height

    ) {

        boolean ups = "ups".equals(filter);

        return new GpuMetricsResponse(

                filter,

                width,

                height,

                List.of(16, 16, 1),

                List.of(
                        (width + 15) / 16,
                        (height + 15) / 16,
                        1
                ),

                threads,

                kernelMs,

                10.0,

                "SUCCESS",

                ups ? 8 : null,

                ups ? 4 : null,

                ups ? 23 : null,

                ups ? 27 : null,

                ups ? 0.85 : null
        );
    }

    private GpuProcessingResponse response(

            UUID responseRequestId,

            UUID responseUserId,

            String filter,

            String contentType,

            String base64,

            long outputBytes,

            String sha256,

            GpuMetricsResponse metrics

    ) {

        return new GpuProcessingResponse(

                responseRequestId,

                responseUserId,

                "SUCCESS",

                filter,

                contentType,

                base64,

                outputBytes,

                sha256,

                metrics
        );
    }

    private GpuProcessingResponse validResponse(
            String filter) {

        return response(

                requestId,

                userId,

                filter,

                "image/png",

                Base64.getEncoder().encodeToString(png),

                png.length,

                hash,

                metrics(
                        filter,
                        1024L,
                        0.5,
                        32,
                        32
                )
        );
    }

    private void assertRejected(
            GpuProcessingResponse response) {

        GpuServiceException exception =
                assertThrows(
                        GpuServiceException.class,
                        () -> validator.validate(
                                response,
                                requestId,
                                userId,
                                "gaussian"
                        )
                );

        assertEquals(502, exception.getHttpStatus());

        assertEquals(
                "INVALID_GPU_RESPONSE",
                exception.getCode()
        );
    }

    // 01 - Resultado valido
    @Test
    void acceptsValidResponse() {

        byte[] result = validator.validate(

                validResponse("gaussian"),

                requestId,

                userId,

                "gaussian"
        );

        assertArrayEquals(png, result);
    }

    // 02 - Filtro institucional valido
    @Test
    void acceptsValidUpsResponse() {

        byte[] result = validator.validate(

                validResponse("ups"),

                requestId,

                userId,

                "ups"
        );

        assertArrayEquals(png, result);
    }

    // 03 - Request ID alterado
    @Test
    void rejectsWrongRequestId() {

        assertRejected(response(

                UUID.randomUUID(),
                userId,
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(png),
                png.length,
                hash,
                metrics("gaussian", 1024L, 0.5, 32, 32)
        ));
    }

    // 04 - User ID alterado
    @Test
    void rejectsWrongUserId() {

        assertRejected(response(

                requestId,
                UUID.randomUUID(),
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(png),
                png.length,
                hash,
                metrics("gaussian", 1024L, 0.5, 32, 32)
        ));
    }

    // 05 - Filtro incorrecto
    @Test
    void rejectsWrongFilter() {

        assertRejected(validResponse("sepia"));
    }

    // 06 - Tipo de contenido incorrecto
    @Test
    void rejectsWrongContentType() {

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/jpeg",
                Base64.getEncoder().encodeToString(png),
                png.length,
                hash,
                metrics("gaussian", 1024L, 0.5, 32, 32)
        ));
    }

    // 07 - Base64 invalido
    @Test
    void rejectsInvalidBase64() {

        String encoded =
                Base64.getEncoder().encodeToString(png);

        String invalid = "!" + encoded.substring(1);

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/png",
                invalid,
                png.length,
                hash,
                metrics("gaussian", 1024L, 0.5, 32, 32)
        ));
    }

    // 08 - Tamano incorrecto
    @Test
    void rejectsWrongOutputSize() {

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(png),
                png.length + 10L,
                hash,
                metrics("gaussian", 1024L, 0.5, 32, 32)
        ));
    }

    // 09 - Hash alterado
    @Test
    void rejectsWrongHash() {

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(png),
                png.length,
                "0".repeat(64),
                metrics("gaussian", 1024L, 0.5, 32, 32)
        ));
    }

    // 10 - Numero de hilos incorrecto
    @Test
    void rejectsWrongThreadCount() {

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(png),
                png.length,
                hash,
                metrics("gaussian", 512L, 0.5, 32, 32)
        ));
    }

    // 11 - Tiempo CUDA negativo
    @Test
    void rejectsNegativeKernelTime() {

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(png),
                png.length,
                hash,
                metrics("gaussian", 1024L, -1.0, 32, 32)
        ));
    }

    // 12 - Tiempo CUDA no finito
    @Test
    void rejectsNanKernelTime() {

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(png),
                png.length,
                hash,
                metrics(
                        "gaussian",
                        1024L,
                        Double.NaN,
                        32,
                        32
                )
        ));
    }

    // 13 - Dimensiones diferentes del PNG
    @Test
    void rejectsWrongImageDimensions() {

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(png),
                png.length,
                hash,
                metrics("gaussian", 4096L, 0.5, 64, 64)
        ));
    }

    // 14 - Archivo que no es PNG
    @Test
    void rejectsInvalidPng() throws Exception {

        byte[] invalid = {1, 2, 3, 4, 5, 6, 7, 8};

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(invalid),
                invalid.length,
                sha256(invalid),
                metrics("gaussian", 1024L, 0.5, 32, 32)
        ));
    }

    // 15 - Metricas ausentes
    @Test
    void rejectsMissingMetrics() {

        assertRejected(response(

                requestId,
                userId,
                "gaussian",
                "image/png",
                Base64.getEncoder().encodeToString(png),
                png.length,
                hash,
                null
        ));
    }
}
