package ec.edu.ups.upsglam.service;

import ec.edu.ups.upsglam.client.SupabaseHistoryClient;
import ec.edu.ups.upsglam.client.SupabaseStorageClient;
import ec.edu.ups.upsglam.dto.JobHistoryResponse;
import ec.edu.ups.upsglam.dto.DownloadAuthorizationResponse;
import ec.edu.ups.upsglam.exception.ProcessingServiceException;
import ec.edu.ups.upsglam.exception.SupabaseServiceException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class JobHistoryService {

    private static final Logger log =
            LoggerFactory.getLogger(
                    JobHistoryService.class
            );

    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89,
            0x50,
            0x4E,
            0x47,
            0x0D,
            0x0A,
            0x1A,
            0x0A
    };

    private final SupabaseHistoryClient historyClient;

    private final SupabaseStorageClient storageClient;

    public JobHistoryService(

            SupabaseHistoryClient historyClient,

            SupabaseStorageClient storageClient

    ) {

        this.historyClient = historyClient;

        this.storageClient = storageClient;
    }

    // =====================================================
    // 01 - CONSULTAR HISTORIAL PROPIO
    // =====================================================

    public Mono<List<JobHistoryResponse>> findHistory(

            UUID userId,

            int limit,

            int offset

    ) {

        return historyClient

                .findHistory(userId, limit, offset)

                .onErrorMap(

                        SupabaseServiceException.class,

                        error -> normalize(error, null)
                );
    }

    // =====================================================
    // 02 - CONSULTAR DETALLE DE UN TRABAJO PROPIO
    // =====================================================

    public Mono<JobHistoryResponse> findJob(

            UUID jobId,

            UUID userId

    ) {

        return historyClient

                .findOwnedJob(jobId, userId)

                .onErrorMap(

                        SupabaseServiceException.class,

                        error -> normalize(error, jobId)
                );
    }

    // =====================================================
    // 03 - DESCARGAR RESULTADO AUTORIZADO
    // =====================================================

    public Mono<byte[]> downloadResult(

            UUID jobId,

            UUID userId

    ) {

        return Mono.defer(() ->

                historyClient

                        .authorizeDownload(jobId, userId)

                        .flatMap(authorization ->

                                storageClient

                                        .downloadProcessed(

                                                authorization.ownerId(),

                                                jobId
                                        )

                                        .flatMap(bytes ->

                                                Mono.fromCallable(() ->

                                                        validateResult(

                                                                authorization,

                                                                bytes
                                                        )
                                                )

                                                .subscribeOn(

                                                        Schedulers.boundedElastic()
                                                )
                                        )
                        )

                        .switchIfEmpty(

                                Mono.error(

                                        integrityError(jobId)
                                )
                        )

                        .onErrorMap(

                                SupabaseServiceException.class,

                                error -> normalize(error, jobId)
                        )

                        .doOnSuccess(bytes ->

                                log.info(

                                        "RESULT_DOWNLOAD_SUCCESS "
                                        + "job_id={} user_id={} bytes={}",

                                        jobId,

                                        userId,

                                        bytes.length
                                )
                        )

                        .doOnError(error -> {

                            if (error instanceof
                                    ProcessingServiceException ex) {

                                log.warn(

                                        "RESULT_DOWNLOAD_ERROR "
                                        + "job_id={} user_id={} code={}",

                                        jobId,

                                        userId,

                                        ex.getCode()
                                );

                            } else {

                                log.warn(

                                        "RESULT_DOWNLOAD_ERROR "
                                        + "job_id={} user_id={}",

                                        jobId,

                                        userId
                                );
                            }
                        })
        );
    }

    // =====================================================
    // 04 - VALIDAR INTEGRIDAD DEL RESULTADO
    // =====================================================

    private byte[] validateResult(

            DownloadAuthorizationResponse authorization,

            byte[] bytes

    ) {

        UUID jobId = authorization.jobId();

        if (bytes == null

                || bytes.length < PNG_SIGNATURE.length

                || authorization.outputBytes() == null

                || bytes.length != authorization.outputBytes()) {

            throw integrityError(jobId);
        }

        for (int i = 0; i < PNG_SIGNATURE.length; i++) {

            if (bytes[i] != PNG_SIGNATURE[i]) {

                throw integrityError(jobId);
            }
        }

        String actualSha256 = calculateSha256(bytes);

        if (!actualSha256.equals(

                authorization.outputSha256()

        )) {

            throw integrityError(jobId);
        }

        return bytes;
    }

    // =====================================================
    // 05 - CALCULAR SHA-256
    // =====================================================

    private String calculateSha256(byte[] bytes) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            return HexFormat.of()

                    .formatHex(digest.digest(bytes));

        } catch (NoSuchAlgorithmException error) {

            throw new IllegalStateException(

                    "SHA-256 no disponible",

                    error
            );
        }
    }

    // =====================================================
    // 06 - ERROR DE INTEGRIDAD
    // =====================================================

    private ProcessingServiceException integrityError(

            UUID jobId

    ) {

        return new ProcessingServiceException(

                502,

                "RESULT_INTEGRITY_ERROR",

                "No se pudo verificar la integridad "
                + "de la imagen procesada",

                jobId
        );
    }

    // =====================================================
    // 07 - NORMALIZAR ERRORES DE SUPABASE
    // =====================================================

    private ProcessingServiceException normalize(

            SupabaseServiceException error,

            UUID jobId

    ) {

        int status =
                error.getHttpStatus() >= 500
                        ? error.getHttpStatus()
                        : 502;

        return new ProcessingServiceException(

                status,

                error.getCode(),

                "No se pudo completar la consulta "
                + "del procesamiento",

                jobId
        );
    }
}