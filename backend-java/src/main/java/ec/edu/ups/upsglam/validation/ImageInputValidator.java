
package ec.edu.ups.upsglam.validation;

import ec.edu.ups.upsglam.config.ProcessingProperties;
import ec.edu.ups.upsglam.exception.InputValidationException;
import ec.edu.ups.upsglam.model.ValidatedInputImage;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.event.IIOReadWarningListener;
import javax.imageio.stream.MemoryCacheImageInputStream;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class ImageInputValidator {

    private final ProcessingProperties properties;

    public ImageInputValidator(
            ProcessingProperties properties
    ) {
        this.properties = properties;
    }

    public ValidatedInputImage validate(
            String originalName,
            MediaType declaredType,
            byte[] bytes
    ) {

        if (bytes == null || bytes.length == 0) {
            throw error(
                    400,
                    "EMPTY_IMAGE",
                    "La imagen esta vacia"
            );
        }

        if (bytes.length > properties.maxFileBytes()) {
            throw error(
                    413,
                    "FILE_TOO_LARGE",
                    "La imagen supera el tamano permitido"
            );
        }

        try (
                MemoryCacheImageInputStream input =
                        new MemoryCacheImageInputStream(
                                new ByteArrayInputStream(bytes)
                        )
        ) {

            Iterator<ImageReader> readers =
                    ImageIO.getImageReaders(input);

            if (!readers.hasNext()) {
                throw error(
                        415,
                        "UNSUPPORTED_FORMAT",
                        "Solo se admiten imagenes JPEG y PNG"
                );
            }

            ImageReader reader = readers.next();

            try {

                String format = reader.getFormatName()
                        .toLowerCase(Locale.ROOT);

                MediaType actualType;
                String extension;

                switch (format) {

                    case "jpeg", "jpg" -> {
                        actualType = MediaType.IMAGE_JPEG;
                        extension = "jpg";
                    }

                    case "png" -> {
                        actualType = MediaType.IMAGE_PNG;
                        extension = "png";
                    }

                    default -> throw error(
                            415,
                            "UNSUPPORTED_FORMAT",
                            "Formato de imagen no permitido"
                    );
                }

                if (declaredType == null
                        || !actualType.getType().equalsIgnoreCase(
                                declaredType.getType()
                        )
                        || !actualType.getSubtype().equalsIgnoreCase(
                                declaredType.getSubtype()
                        )) {

                    throw error(
                            415,
                            "CONTENT_TYPE_MISMATCH",
                            "El tipo MIME no coincide con la imagen"
                    );
                }

                reader.setInput(input, true, true);

                int rawWidth = reader.getWidth(0);
                int rawHeight = reader.getHeight(0);

                validateDimensions(rawWidth, rawHeight);

                int orientation = 1;

                if ("jpg".equals(extension)) {
                    orientation = readJpegOrientation(bytes);
                }

                int width = rawWidth;
                int height = rawHeight;

                if (orientation >= 5 && orientation <= 8) {
                    width = rawHeight;
                    height = rawWidth;
                }

                validateDimensions(width, height);

                AtomicBoolean warning =
                        new AtomicBoolean(false);

                IIOReadWarningListener listener =
                        (source, message) -> warning.set(true);

                reader.addIIOReadWarningListener(listener);

                BufferedImage decoded = reader.read(0);

                if (decoded == null) {
                    throw error(
                            422,
                            "INVALID_IMAGE",
                            "No se pudo decodificar la imagen"
                    );
                }

                try {

                    if (warning.get()
                            || decoded.getWidth() != rawWidth
                            || decoded.getHeight() != rawHeight) {

                        throw error(
                                422,
                                "INVALID_IMAGE",
                                "Imagen corrupta o incompleta"
                        );
                    }

                } finally {
                    decoded.flush();
                }

                return new ValidatedInputImage(
                        sanitizeName(originalName, extension),
                        actualType,
                        extension,
                        bytes.clone(),
                        width,
                        height,
                        sha256(bytes)
                );

            } finally {
                reader.dispose();
            }

        } catch (InputValidationException exception) {

            throw exception;

        } catch (IOException | RuntimeException exception) {

            throw error(
                    422,
                    "INVALID_IMAGE",
                    "No se pudo validar la imagen"
            );
        }
    }

    private void validateDimensions(
            int width,
            int height
    ) {

        if (width < 1
                || height < 1
                || width > properties.maxWidth()
                || height > properties.maxHeight()) {

            throw error(
                    422,
                    "INVALID_DIMENSIONS",
                    "Las dimensiones superan los limites permitidos"
            );
        }
    }

    private String sanitizeName(
            String name,
            String extension
    ) {

        if (name == null || name.isBlank()) {
            return "original." + extension;
        }

        String normalized = name.replace('\\', '/');

        normalized = normalized.substring(
                normalized.lastIndexOf('/') + 1
        );

        normalized = normalized.replaceAll(
                "[^a-zA-Z0-9._-]",
                "_"
        );

        if (normalized.isBlank()
                || ".".equals(normalized)
                || "..".equals(normalized)) {

            return "original." + extension;
        }

        if (normalized.length() > 255) {
            normalized = normalized.substring(0, 255);
        }

        return normalized;
    }

    private String sha256(byte[] bytes) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            return HexFormat.of().formatHex(
                    digest.digest(bytes)
            );

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 no disponible",
                    exception
            );
        }
    }

    private int readJpegOrientation(byte[] bytes) {

        int position = 2;

        while (position + 4 <= bytes.length) {

            if ((bytes[position] & 0xFF) != 0xFF) {
                break;
            }

            while (position < bytes.length
                    && (bytes[position] & 0xFF) == 0xFF) {
                position++;
            }

            if (position >= bytes.length) {
                break;
            }

            int marker = bytes[position++] & 0xFF;

            if (marker == 0xDA || marker == 0xD9) {
                break;
            }

            if (marker == 0x01
                    || (marker >= 0xD0 && marker <= 0xD7)) {
                continue;
            }

            if (position + 2 > bytes.length) {
                break;
            }

            int length =
                    ((bytes[position] & 0xFF) << 8)
                    | (bytes[position + 1] & 0xFF);

            if (length < 2
                    || position + length > bytes.length) {
                break;
            }

            int start = position + 2;

            if (marker == 0xE1
                    && length >= 16
                    && bytes[start] == 'E'
                    && bytes[start + 1] == 'x'
                    && bytes[start + 2] == 'i'
                    && bytes[start + 3] == 'f'
                    && bytes[start + 4] == 0
                    && bytes[start + 5] == 0) {

                return parseTiffOrientation(
                        bytes,
                        start + 6,
                        position + length
                );
            }

            position += length;
        }

        return 1;
    }

    private int parseTiffOrientation(
            byte[] bytes,
            int start,
            int end
    ) {

        try {

            int length = end - start;

            if (length < 8) {
                return 1;
            }

            ByteBuffer buffer = ByteBuffer.wrap(
                    bytes,
                    start,
                    length
            ).slice();

            if (buffer.get(0) == 'I'
                    && buffer.get(1) == 'I') {

                buffer.order(ByteOrder.LITTLE_ENDIAN);

            } else if (buffer.get(0) == 'M'
                    && buffer.get(1) == 'M') {

                buffer.order(ByteOrder.BIG_ENDIAN);

            } else {
                return 1;
            }

            if (Short.toUnsignedInt(
                    buffer.getShort(2)
            ) != 42) {

                return 1;
            }

            long offset = Integer.toUnsignedLong(
                    buffer.getInt(4)
            );

            if (offset < 8 || offset > length - 2L) {
                return 1;
            }

            int directory = (int) offset;

            int entries = Short.toUnsignedInt(
                    buffer.getShort(directory)
            );

            for (int i = 0; i < entries; i++) {

                long entry =
                        directory + 2L + i * 12L;

                if (entry + 12 > length) {
                    break;
                }

                int index = (int) entry;

                int tag = Short.toUnsignedInt(
                        buffer.getShort(index)
                );

                if (tag == 0x0112) {

                    int type = Short.toUnsignedInt(
                            buffer.getShort(index + 2)
                    );

                    long count = Integer.toUnsignedLong(
                            buffer.getInt(index + 4)
                    );

                    if (type == 3 && count == 1) {

                        int orientation =
                                Short.toUnsignedInt(
                                        buffer.getShort(index + 8)
                                );

                        return orientation >= 1
                                && orientation <= 8
                                ? orientation : 1;
                    }
                }
            }

        } catch (IndexOutOfBoundsException exception) {
            return 1;
        }

        return 1;
    }

    private InputValidationException error(
            int status,
            String code,
            String message
    ) {

        return new InputValidationException(
                status,
                code,
                message
        );
    }
}
