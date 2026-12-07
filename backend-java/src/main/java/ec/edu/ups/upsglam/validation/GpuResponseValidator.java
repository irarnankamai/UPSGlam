
package ec.edu.ups.upsglam.validation;

import ec.edu.ups.upsglam.config.ProcessingProperties;
import ec.edu.ups.upsglam.dto.GpuMetricsResponse;
import ec.edu.ups.upsglam.dto.GpuProcessingResponse;
import ec.edu.ups.upsglam.exception.GpuServiceException;

import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

@Component
public class GpuResponseValidator {

    private final ProcessingProperties properties;

    public GpuResponseValidator(
            ProcessingProperties properties) {

        this.properties = properties;
    }

    // =====================================================
    // VALIDACION GENERAL DE LA RESPUESTA
    // =====================================================

    public byte[] validate(

            GpuProcessingResponse response,
            UUID requestId,
            UUID userId,
            String filter

    ) {

        require(response != null,
                "Respuesta GPU ausente");

        require(requestId != null
                        && requestId.equals(response.requestId()),
                "Request ID no coincide");

        require(userId != null
                        && userId.equals(response.userId()),
                "User ID no coincide");

        require(filter != null
                        && filter.equals(response.filter()),
                "Filtro no coincide");

        require("SUCCESS".equals(response.status()),
                "Estado GPU incorrecto");

        require("image/png".equals(response.contentType()),
                "Formato de salida incorrecto");

        GpuMetricsResponse metrics = response.metrics();

        validateMetrics(metrics, filter);

        byte[] image = decodeImage(response);

        validateHash(image, response.sha256());

        validatePng(
                image,
                metrics.width(),
                metrics.height()
        );

        return image;
    }

    // =====================================================
    // VALIDACION DE METRICAS CUDA
    // =====================================================

    private void validateMetrics(

            GpuMetricsResponse metrics,
            String filter

    ) {

        require(metrics != null,
                "Metricas CUDA ausentes");

        require(filter.equals(metrics.filter()),
                "Filtro de metricas incorrecto");

        require("SUCCESS".equals(metrics.status()),
                "Estado de metricas incorrecto");

        require(metrics.width() != null
                        && metrics.width() >= 1
                        && metrics.width() <= properties.maxWidth(),
                "Ancho de imagen incorrecto");

        require(metrics.height() != null
                        && metrics.height() >= 1
                        && metrics.height() <= properties.maxHeight(),
                "Alto de imagen incorrecto");

        validateDimensions(metrics.block(), "block");

        validateDimensions(metrics.grid(), "grid");

        // Configuracion real de los seis kernels UPSGlam.
        require(
                List.of(16, 16, 1).equals(metrics.block()),
                "Dimensiones de bloque inesperadas"
        );

        int expectedGridX = (metrics.width() + 15) / 16;

        int expectedGridY = (metrics.height() + 15) / 16;

        require(
                List.of(
                        expectedGridX,
                        expectedGridY,
                        1
                ).equals(metrics.grid()),
                "Dimensiones de grid incorrectas"
        );

        long threadsPerBlock = product(metrics.block());

        long totalBlocks = product(metrics.grid());

        require(threadsPerBlock <= 1024,
                "Limite de hilos por bloque excedido");

        long expectedThreads =
                threadsPerBlock * totalBlocks;

        require(metrics.totalThreads() != null
                        && metrics.totalThreads() == expectedThreads,
                "Total de hilos CUDA incorrecto");

        long pixels =
                (long) metrics.width() * metrics.height();

        require(expectedThreads >= pixels,
                "Cobertura CUDA insuficiente");

        require(validTime(metrics.kernelMs()),
                "Tiempo de kernel incorrecto");

        require(validTime(metrics.processingMs()),
                "Tiempo de procesamiento incorrecto");

        require(
                metrics.processingMs() + 0.001
                        >= metrics.kernelMs(),
                "Tiempos de procesamiento inconsistentes"
        );

        if ("ups".equals(filter)) {

            validateUpsMetrics(metrics);

        } else {

            require(
                    metrics.logoWidth() == null
                            && metrics.logoHeight() == null
                            && metrics.offsetX() == null
                            && metrics.offsetY() == null
                            && metrics.opacity() == null,
                    "Metricas UPS en filtro no institucional"
            );
        }
    }

    // =====================================================
    // VALIDACION DEL FILTRO INSTITUCIONAL
    // =====================================================

    private void validateUpsMetrics(
            GpuMetricsResponse metrics) {

        require(metrics.logoWidth() != null
                        && metrics.logoWidth() > 0
                        && metrics.logoWidth() <= metrics.width(),
                "Ancho del logo incorrecto");

        require(metrics.logoHeight() != null
                        && metrics.logoHeight() > 0
                        && metrics.logoHeight() <= metrics.height(),
                "Alto del logo incorrecto");

        require(metrics.offsetX() != null
                        && metrics.offsetX() >= 0,
                "Posicion horizontal incorrecta");

        require(metrics.offsetY() != null
                        && metrics.offsetY() >= 0,
                "Posicion vertical incorrecta");

        require(
                (long) metrics.offsetX()
                        + metrics.logoWidth()
                        <= metrics.width(),
                "Logo fuera del ancho de la imagen"
        );

        require(
                (long) metrics.offsetY()
                        + metrics.logoHeight()
                        <= metrics.height(),
                "Logo fuera del alto de la imagen"
        );

        require(metrics.opacity() != null
                        && Double.isFinite(metrics.opacity())
                        && metrics.opacity() >= 0.0
                        && metrics.opacity() <= 1.0,
                "Opacidad institucional incorrecta");
    }

    // =====================================================
    // VALIDACION DE DIMENSIONES
    // =====================================================

    private void validateDimensions(

            List<Integer> dimensions,
            String name

    ) {

        require(dimensions != null
                        && dimensions.size() == 3,
                "Dimensiones CUDA invalidas: " + name);

        for (Integer value : dimensions) {

            require(value != null && value > 0,
                    "Dimension CUDA no positiva: " + name);
        }
    }

    private long product(List<Integer> dimensions) {

        return (long) dimensions.get(0)
                * dimensions.get(1)
                * dimensions.get(2);
    }

    private boolean validTime(Double value) {

        return value != null
                && Double.isFinite(value)
                && value >= 0.0;
    }

    // =====================================================
    // DECODIFICACION BASE64
    // =====================================================

    private byte[] decodeImage(
            GpuProcessingResponse response) {

        require(response.outputBytes() != null
                        && response.outputBytes() > 0
                        && response.outputBytes()
                        <= properties.maxOutputBytes(),
                "Tamano de salida incorrecto");

        String encoded = response.imageBase64();

        require(encoded != null && !encoded.isBlank(),
                "Imagen Base64 ausente");

        long expectedEncodedLength =
                4L * ((response.outputBytes() + 2L) / 3L);

        require(encoded.length() == expectedEncodedLength,
                "Longitud Base64 incorrecta");

        byte[] decoded;

        try {

            decoded = Base64.getDecoder().decode(encoded);

        } catch (IllegalArgumentException exception) {

            throw invalid("Codificacion Base64 invalida");
        }

        require(decoded.length == response.outputBytes(),
                "Cantidad de bytes no coincide");

        require(decoded.length <= properties.maxOutputBytes(),
                "Imagen de salida demasiado grande");

        return decoded;
    }

    // =====================================================
    // VALIDACION DE INTEGRIDAD SHA-256
    // =====================================================

    private void validateHash(

            byte[] image,
            String expectedHash

    ) {

        require(expectedHash != null
                        && expectedHash.matches("[0-9a-f]{64}"),
                "SHA-256 recibido incorrecto");

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            String actualHash =
                    HexFormat.of().formatHex(
                            digest.digest(image)
                    );

            require(actualHash.equals(expectedHash),
                    "Integridad SHA-256 incorrecta");

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 no disponible",
                    exception
            );
        }
    }

    // =====================================================
    // VALIDACION DEL FORMATO PNG Y DIMENSIONES REALES
    // =====================================================

    private void validatePng(

            byte[] image,
            int expectedWidth,
            int expectedHeight

    ) {

        byte[] signature = {

                (byte) 0x89,
                0x50,
                0x4E,
                0x47,
                0x0D,
                0x0A,
                0x1A,
                0x0A
        };

        require(image.length >= signature.length,
                "Archivo PNG incompleto");

        for (int i = 0; i < signature.length; i++) {

            require(image[i] == signature[i],
                    "Firma binaria PNG incorrecta");
        }

        try (
                MemoryCacheImageInputStream input =
                        new MemoryCacheImageInputStream(
                                new ByteArrayInputStream(image)
                        )
        ) {

            Iterator<ImageReader> readers =
                    ImageIO.getImageReaders(input);

            require(readers.hasNext(),
                    "Imagen PNG no reconocida");

            ImageReader reader = readers.next();

            try {

                require(
                        "png".equalsIgnoreCase(
                                reader.getFormatName()
                        ),
                        "Formato binario no permitido"
                );

                reader.setInput(input, true, true);

                int width = reader.getWidth(0);

                int height = reader.getHeight(0);

                require(width == expectedWidth
                                && height == expectedHeight,
                        "Dimensiones PNG no coinciden");

                require(width >= 1
                                && width <= properties.maxWidth()
                                && height >= 1
                                && height <= properties.maxHeight(),
                        "Dimensiones PNG fuera de limites");

                BufferedImage decoded = reader.read(0);

                require(decoded != null
                                && decoded.getWidth() == width
                                && decoded.getHeight() == height,
                        "No se pudo decodificar la imagen PNG");

                decoded.flush();

            } finally {

                reader.dispose();
            }

        } catch (IOException exception) {

            throw invalid("Archivo PNG corrupto");
        }
    }

    // =====================================================
    // CONTROL DE ERRORES
    // =====================================================

    private void require(

            boolean condition,
            String message

    ) {

        if (!condition) {

            throw invalid(message);
        }
    }

    private GpuServiceException invalid(String message) {

        return new GpuServiceException(
                502,
                "INVALID_GPU_RESPONSE",
                message
        );
    }
}
