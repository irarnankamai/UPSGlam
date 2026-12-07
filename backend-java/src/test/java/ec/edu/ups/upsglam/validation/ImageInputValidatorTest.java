
package ec.edu.ups.upsglam.validation;

import ec.edu.ups.upsglam.config.ProcessingProperties;
import ec.edu.ups.upsglam.exception.InputValidationException;
import ec.edu.ups.upsglam.model.ValidatedInputImage;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import javax.imageio.ImageIO;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class ImageInputValidatorTest {

    private final ImageInputValidator validator =
            new ImageInputValidator(
                    new ProcessingProperties(
                            20971520L,
                            52428800L,
                            4096,
                            4096,
                            2
                    )
            );

    private byte[] createImage(
            String format,
            int width,
            int height
    ) throws IOException {

        BufferedImage image = new BufferedImage(
                width,
                height,
                BufferedImage.TYPE_INT_RGB
        );

        try (
                ByteArrayOutputStream output =
                        new ByteArrayOutputStream()
        ) {

            assertTrue(
                    ImageIO.write(image, format, output)
            );

            return output.toByteArray();

        } finally {
            image.flush();
        }
    }

    private void assertRejected(
            byte[] bytes,
            MediaType type,
            int status,
            String code
    ) {

        InputValidationException exception =
                assertThrows(
                        InputValidationException.class,
                        () -> validator.validate(
                                "test",
                                type,
                                bytes
                        )
                );

        assertEquals(status, exception.getHttpStatus());

        assertEquals(code, exception.getCode());
    }

    private byte[] withExifOrientation(
            byte[] jpeg,
            int orientation
    ) throws IOException {

        byte[] exif = {

                (byte) 0xFF, (byte) 0xE1,
                0x00, 0x22,

                'E', 'x', 'i', 'f', 0, 0,

                'I', 'I', 42, 0,

                8, 0, 0, 0,

                1, 0,

                0x12, 0x01,

                3, 0,

                1, 0, 0, 0,

                (byte) orientation, 0, 0, 0,

                0, 0, 0, 0
        };

        try (
                ByteArrayOutputStream output =
                        new ByteArrayOutputStream()
        ) {

            output.write(jpeg, 0, 2);

            output.write(exif);

            output.write(jpeg, 2, jpeg.length - 2);

            return output.toByteArray();
        }
    }

    // 01 - JPEG valido

    @Test
    void acceptsJpeg() throws Exception {

        byte[] bytes = createImage("jpeg", 100, 80);

        ValidatedInputImage result =
                validator.validate(
                        "photo.jpg",
                        MediaType.IMAGE_JPEG,
                        bytes
                );

        assertEquals(100, result.width());
        assertEquals(80, result.height());
        assertEquals("jpg", result.extension());
        assertEquals(MediaType.IMAGE_JPEG, result.contentType());
        assertArrayEquals(bytes, result.bytes());
    }

    // 02 - PNG valido

    @Test
    void acceptsPng() throws Exception {

        byte[] bytes = createImage("png", 80, 100);

        ValidatedInputImage result =
                validator.validate(
                        "photo.png",
                        MediaType.IMAGE_PNG,
                        bytes
                );

        assertEquals(80, result.width());
        assertEquals(100, result.height());
        assertEquals("png", result.extension());
        assertEquals(MediaType.IMAGE_PNG, result.contentType());
    }

    // 03 - Integridad SHA-256

    @Test
    void calculatesCorrectHash() throws Exception {

        byte[] bytes = createImage("png", 20, 20);

        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(bytes)
        );

        ValidatedInputImage result =
                validator.validate(
                        "test.png",
                        MediaType.IMAGE_PNG,
                        bytes
                );

        assertEquals(expected, result.sha256());
        assertEquals(bytes.length, result.sizeBytes());
    }

    // 04 - Imagen vacia

    @Test
    void rejectsEmptyImage() {

        assertRejected(
                new byte[0],
                MediaType.IMAGE_PNG,
                400,
                "EMPTY_IMAGE"
        );
    }

    // 05 - Imagen nula

    @Test
    void rejectsNullImage() {

        assertRejected(
                null,
                MediaType.IMAGE_JPEG,
                400,
                "EMPTY_IMAGE"
        );
    }

    // 06 - Tamano superior a 20 MiB

    @Test
    void rejectsOversizedImage() {

        assertRejected(
                new byte[20971521],
                MediaType.IMAGE_JPEG,
                413,
                "FILE_TOO_LARGE"
        );
    }

    // 07 - Formato GIF no permitido

    @Test
    void rejectsGif() throws Exception {

        assertRejected(
                createImage("gif", 20, 20),
                MediaType.IMAGE_GIF,
                415,
                "UNSUPPORTED_FORMAT"
        );
    }

    // 08 - Archivo de texto disfrazado

    @Test
    void rejectsFakeImage() {

        assertRejected(
                new byte[]{65, 66, 67, 68},
                MediaType.IMAGE_PNG,
                415,
                "UNSUPPORTED_FORMAT"
        );
    }

    // 09 - MIME incorrecto

    @Test
    void rejectsIncorrectMime() throws Exception {

        assertRejected(
                createImage("png", 20, 20),
                MediaType.IMAGE_JPEG,
                415,
                "CONTENT_TYPE_MISMATCH"
        );
    }

    // 10 - MIME ausente

    @Test
    void rejectsMissingMime() throws Exception {

        assertRejected(
                createImage("jpeg", 20, 20),
                null,
                415,
                "CONTENT_TYPE_MISMATCH"
        );
    }

    // 11 - Ancho superior al permitido

    @Test
    void rejectsExcessiveWidth() throws Exception {

        assertRejected(
                createImage("png", 4097, 1),
                MediaType.IMAGE_PNG,
                422,
                "INVALID_DIMENSIONS"
        );
    }

    // 12 - Alto superior al permitido

    @Test
    void rejectsExcessiveHeight() throws Exception {

        assertRejected(
                createImage("png", 1, 4097),
                MediaType.IMAGE_PNG,
                422,
                "INVALID_DIMENSIONS"
        );
    }

    // 13 - Dimensiones minimas

    @Test
    void acceptsMinimumDimensions() throws Exception {

        ValidatedInputImage result =
                validator.validate(
                        "small.png",
                        MediaType.IMAGE_PNG,
                        createImage("png", 1, 1)
                );

        assertEquals(1, result.width());
        assertEquals(1, result.height());
    }

    // 14 - Ancho maximo permitido

    @Test
    void acceptsMaximumWidth() throws Exception {

        ValidatedInputImage result =
                validator.validate(
                        "wide.png",
                        MediaType.IMAGE_PNG,
                        createImage("png", 4096, 1)
                );

        assertEquals(4096, result.width());
    }

    // 15 - PNG truncado

    @Test
    void rejectsTruncatedPng() throws Exception {

        byte[] bytes = createImage("png", 100, 100);

        byte[] truncated = Arrays.copyOf(bytes, 33);

        assertRejected(
                truncated,
                MediaType.IMAGE_PNG,
                422,
                "INVALID_IMAGE"
        );
    }

    // 16 - JPEG truncado

    @Test
    void rejectsTruncatedJpeg() throws Exception {

        byte[] bytes = createImage("jpeg", 100, 100);

        byte[] truncated = Arrays.copyOf(bytes, 20);

        assertRejected(
                truncated,
                MediaType.IMAGE_JPEG,
                422,
                "INVALID_IMAGE"
        );
    }

    // 17 - Sanitizacion del nombre

    @Test
    void sanitizesFileName() throws Exception {

        ValidatedInputImage result =
                validator.validate(
                        "../../foto prueba.png",
                        MediaType.IMAGE_PNG,
                        createImage("png", 20, 20)
                );

        assertEquals(
                "foto_prueba.png",
                result.originalName()
        );
    }

    // 18 - Nombre predeterminado

    @Test
    void generatesDefaultName() throws Exception {

        ValidatedInputImage result =
                validator.validate(
                        null,
                        MediaType.IMAGE_JPEG,
                        createImage("jpeg", 20, 20)
                );

        assertEquals(
                "original.jpg",
                result.originalName()
        );
    }

    // 19 - Orientacion EXIF 6

    @Test
    void handlesExifRotation() throws Exception {

        byte[] jpeg = withExifOrientation(
                createImage("jpeg", 120, 80),
                6
        );

        ValidatedInputImage result =
                validator.validate(
                        "rotated.jpg",
                        MediaType.IMAGE_JPEG,
                        jpeg
                );

        assertEquals(80, result.width());
        assertEquals(120, result.height());

        assertArrayEquals(jpeg, result.bytes());
    }

    // 20 - Orientacion EXIF 1

    @Test
    void preservesNormalExifDimensions() throws Exception {

        byte[] jpeg = withExifOrientation(
                createImage("jpeg", 120, 80),
                1
        );

        ValidatedInputImage result =
                validator.validate(
                        "normal.jpg",
                        MediaType.IMAGE_JPEG,
                        jpeg
                );

        assertEquals(120, result.width());
        assertEquals(80, result.height());
    }
}
