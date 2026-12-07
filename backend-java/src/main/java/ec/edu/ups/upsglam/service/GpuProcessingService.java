
package ec.edu.ups.upsglam.service;

import ec.edu.ups.upsglam.client.GpuClient;
import ec.edu.ups.upsglam.model.ValidatedGpuResult;
import ec.edu.ups.upsglam.validation.GpuResponseValidator;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.UUID;

@Service
public class GpuProcessingService {

    private final GpuClient gpuClient;

    private final GpuResponseValidator validator;

    public GpuProcessingService(

            GpuClient gpuClient,

            GpuResponseValidator validator

    ) {

        this.gpuClient = gpuClient;

        this.validator = validator;
    }

    public Mono<ValidatedGpuResult> process(

            UUID requestId,

            UUID userId,

            String filter,

            byte[] image,

            MediaType contentType,

            Double opacity,

            Double logoWidth

    ) {

        return gpuClient.process(

                requestId,

                userId,

                filter,

                image,

                contentType,

                opacity,

                logoWidth

        ).flatMap(response ->

                Mono.fromCallable(() -> {

                    byte[] validatedImage =
                            validator.validate(
                                    response,
                                    requestId,
                                    userId,
                                    filter
                            );

                    return new ValidatedGpuResult(
                            response,
                            validatedImage
                    );

                }).subscribeOn(
                        Schedulers.boundedElastic()
                )
        );
    }
}
