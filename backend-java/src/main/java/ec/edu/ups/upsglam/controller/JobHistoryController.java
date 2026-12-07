package ec.edu.ups.upsglam.controller;

import ec.edu.ups.upsglam.dto.JobHistoryResponse;
import ec.edu.ups.upsglam.exception.InputValidationException;
import ec.edu.ups.upsglam.security.AuthenticatedUser;
import ec.edu.ups.upsglam.service.JobHistoryService;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.security.core.Authentication;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.web.server.ResponseStatusException;

import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class JobHistoryController {

    private final JobHistoryService historyService;

    public JobHistoryController(

            JobHistoryService historyService

    ) {

        this.historyService = historyService;
    }

    // =====================================================
    // 01 - HISTORIAL DEL USUARIO
    // =====================================================

    @GetMapping(

            value = "/history",

            produces = MediaType.APPLICATION_JSON_VALUE

    )
    public Mono<ResponseEntity<List<JobHistoryResponse>>>
    history(

            Authentication authentication,

            @RequestParam(
                    name = "limit",
                    defaultValue = "20"
            )
            String limit,

            @RequestParam(
                    name = "offset",
                    defaultValue = "0"
            )
            String offset

    ) {

        return Mono.defer(() -> {

            UUID userId = authenticatedUser(authentication);

            int parsedLimit = parsePagination(limit);

            int parsedOffset = parsePagination(offset);

            if (parsedLimit < 1

                    || parsedLimit > 100

                    || parsedOffset < 0) {

                throw invalidPagination();
            }

            return historyService

                    .findHistory(

                            userId,

                            parsedLimit,

                            parsedOffset
                    )

                    .map(rows ->

                            ResponseEntity.ok()

                                    .cacheControl(
                                            CacheControl.noStore()
                                    )

                                    .body(rows)
                    );
        });
    }

    // =====================================================
    // 02 - DETALLE DE UN TRABAJO PROPIO
    // =====================================================

    @GetMapping(

            value = "/jobs/{id}",

            produces = MediaType.APPLICATION_JSON_VALUE

    )
    public Mono<ResponseEntity<JobHistoryResponse>>
    jobDetails(

            Authentication authentication,

            @PathVariable("id")
            String id

    ) {

        return Mono.defer(() -> {

            UUID userId = authenticatedUser(authentication);

            UUID jobId = parseJobId(id);

            return historyService

                    .findJob(jobId, userId)

                    .map(job ->

                            ResponseEntity.ok()

                                    .cacheControl(
                                            CacheControl.noStore()
                                    )

                                    .body(job)
                    );
        });
    }

    // =====================================================
    // 03 - DESCARGA SEGURA DE IMAGEN PROCESADA
    // =====================================================

    @GetMapping(

            value = "/jobs/{id}/result",

            produces = MediaType.IMAGE_PNG_VALUE

    )
    public Mono<ResponseEntity<byte[]>>
    downloadResult(

            Authentication authentication,

            @PathVariable("id")
            String id

    ) {

        return Mono.defer(() -> {

            UUID userId = authenticatedUser(authentication);

            UUID jobId = parseJobId(id);

            return historyService

                    .downloadResult(jobId, userId)

                    .map(bytes ->

                            ResponseEntity.ok()

                                    .contentType(
                                            MediaType.IMAGE_PNG
                                    )

                                    .contentLength(bytes.length)

                                    .cacheControl(
                                            CacheControl.noStore()
                                    )

                                    .header(

                                            "Content-Disposition",

                                            "inline; filename=\""
                                            + jobId
                                            + ".png\""
                                    )

                                    .header(

                                            "X-Content-Type-Options",

                                            "nosniff"
                                    )

                                    .body(bytes)
                    );
        });
    }

    // =====================================================
    // 04 - IDENTIDAD AUTENTICADA
    // =====================================================

    private UUID authenticatedUser(

            Authentication authentication

    ) {

        if (authentication == null

                || !authentication.isAuthenticated()

                || !(authentication.getPrincipal()
                        instanceof AuthenticatedUser user)) {

            throw new ResponseStatusException(

                    HttpStatus.UNAUTHORIZED,

                    "Autenticacion requerida"
            );
        }

        return user.id();
    }

    // =====================================================
    // 05 - VALIDAR IDENTIFICADOR UUID
    // =====================================================

    private UUID parseJobId(String value) {

        try {

            if (value == null

                    || !value.matches(

                            "[0-9a-fA-F]{8}-"
                            + "[0-9a-fA-F]{4}-"
                            + "[0-9a-fA-F]{4}-"
                            + "[0-9a-fA-F]{4}-"
                            + "[0-9a-fA-F]{12}"
                    )) {

                throw new IllegalArgumentException();
            }

            return UUID.fromString(value);

        } catch (IllegalArgumentException error) {

            throw new InputValidationException(

                    400,

                    "INVALID_JOB_ID",

                    "El identificador del procesamiento "
                    + "debe ser un UUID valido"
            );
        }
    }

    // =====================================================
    // 06 - VALIDAR PAGINACION
    // =====================================================

    private int parsePagination(String value) {

        try {

            return Integer.parseInt(value);

        } catch (NumberFormatException error) {

            throw invalidPagination();
        }
    }

    private InputValidationException invalidPagination() {

        return new InputValidationException(

                400,

                "INVALID_PAGINATION",

                "Limit debe estar entre 1 y 100 "
                + "y offset debe ser mayor o igual a 0"
        );
    }
}