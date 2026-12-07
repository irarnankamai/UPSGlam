
package ec.edu.ups.upsglam.controller;

import ec.edu.ups.upsglam.config.ProcessingProperties;

import ec.edu.ups.upsglam.dto.ProcessingJobResponse;

import ec.edu.ups.upsglam.exception.InputValidationException;

import ec.edu.ups.upsglam.security.AuthenticatedUser;

import ec.edu.ups.upsglam.service.ProcessingOrchestrationService;

import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.http.codec.multipart.FilePart;
import org.springframework.http.codec.multipart.FormFieldPart;
import org.springframework.http.codec.multipart.Part;

import org.springframework.security.core.Authentication;

import org.springframework.util.MultiValueMap;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/process")
public class ProcessingController {

    private static final Set<String> ALLOWED_FIELDS =
            Set.of(
                    "image",
                    "filter",
                    "opacity",
                    "logo_width"
            );

    private final ProcessingOrchestrationService
            processingService;

    private final ProcessingProperties properties;

    public ProcessingController(
            ProcessingOrchestrationService processingService,
            ProcessingProperties properties
    ) {

        this.processingService = processingService;

        this.properties = properties;
    }

    @PostMapping(
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProcessingJobResponse>> process(
            Authentication authentication,
            ServerWebExchange exchange
    ) {

        if (authentication == null
                || !authentication.isAuthenticated()
                || !(authentication.getPrincipal()
                instanceof AuthenticatedUser user)) {

            return Mono.error(
                    new ResponseStatusException(
                            HttpStatus.UNAUTHORIZED
                    )
            );
        }

        return exchange.getMultipartData()

                .flatMap(parts -> {

                    validateFields(parts);

                    FilePart image = requireImage(parts);

                    String filter = readField(
                            parts,
                            "filter",
                            true
                    );

                    Double opacity = readDouble(
                            parts,
                            "opacity"
                    );

                    Double logoWidth = readDouble(
                            parts,
                            "logo_width"
                    );

                    MediaType contentType =
                            image.headers().getContentType();

                    return readImage(image)

                            .flatMap(bytes ->
                                    processingService.process(
                                            user.id(),
                                            image.filename(),
                                            contentType,
                                            bytes,
                                            filter,
                                            opacity,
                                            logoWidth
                                    )
                            );
                })

                .map(response ->
                        ResponseEntity.ok()
                                .cacheControl(
                                        CacheControl.noStore()
                                )
                                .body(response)
                )

                .onErrorMap(
                        DataBufferLimitException.class,
                        error -> new InputValidationException(
                                413,
                                "FILE_TOO_LARGE",
                                "La imagen supera el limite permitido"
                        )
                );
    }

    // =====================================================
    // VALIDACION DE CAMPOS MULTIPART
    // =====================================================

    private void validateFields(
            MultiValueMap<String, Part> parts
    ) {

        for (String name : parts.keySet()) {

            if (!ALLOWED_FIELDS.contains(name)) {

                throw new InputValidationException(
                        400,
                        "UNKNOWN_FIELD",
                        "La solicitud contiene campos no permitidos"
                );
            }

            List<Part> values = parts.get(name);

            if (values == null || values.size() != 1) {

                throw new InputValidationException(
                        400,
                        "DUPLICATE_FIELD",
                        "No se permiten campos duplicados"
                );
            }
        }
    }

    // =====================================================
    // VALIDACION DEL ARCHIVO
    // =====================================================

    private FilePart requireImage(
            MultiValueMap<String, Part> parts
    ) {

        Part part = parts.getFirst("image");

        if (!(part instanceof FilePart file)) {

            throw new InputValidationException(
                    400,
                    "MISSING_IMAGE",
                    "Debe proporcionar un archivo de imagen"
            );
        }

        return file;
    }

    // =====================================================
    // LECTURA DE PARAMETROS
    // =====================================================

    private String readField(
            MultiValueMap<String, Part> parts,
            String name,
            boolean required
    ) {

        Part part = parts.getFirst(name);

        if (part == null) {

            if (required) {

                throw new InputValidationException(
                        400,
                        "MISSING_FIELD",
                        "Falta el campo obligatorio: " + name
                );
            }

            return null;
        }

        if (!(part instanceof FormFieldPart field)) {

            throw new InputValidationException(
                    400,
                    "INVALID_FIELD",
                    "Tipo de campo incorrecto: " + name
            );
        }

        String value = field.value();

        if (value == null
                || value.isBlank()
                || value.length() > 100) {

            throw new InputValidationException(
                    400,
                    "INVALID_FIELD",
                    "Valor de campo incorrecto: " + name
            );
        }

        return value.trim();
    }

    private Double readDouble(
            MultiValueMap<String, Part> parts,
            String name
    ) {

        String value = readField(
                parts,
                name,
                false
        );

        if (value == null) {

            return null;
        }

        try {

            double number = Double.parseDouble(value);

            if (!Double.isFinite(number)) {

                throw new NumberFormatException();
            }

            return number;

        } catch (NumberFormatException error) {

            throw new InputValidationException(
                    422,
                    "INVALID_PARAMETER",
                    "Parametro numerico incorrecto: " + name
            );
        }
    }

    // =====================================================
    // LECTURA LIMITADA Y LIBERACION DE MEMORIA
    // =====================================================

    private Mono<byte[]> readImage(FilePart image) {

        int maxBytes = Math.toIntExact(
                properties.maxFileBytes()
        );

        return DataBufferUtils.join(
                        image.content(),
                        maxBytes
                )

                .map(buffer -> {

                    try {

                        byte[] bytes = new byte[
                                buffer.readableByteCount()
                        ];

                        buffer.read(bytes);

                        return bytes;

                    } finally {

                        DataBufferUtils.release(buffer);
                    }
                })

                .filter(bytes -> bytes.length > 0)

                .switchIfEmpty(
                        Mono.error(
                                new InputValidationException(
                                        400,
                                        "EMPTY_IMAGE",
                                        "El archivo de imagen esta vacio"
                                )
                        )
                );
    }
}
