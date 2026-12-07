
package ec.edu.ups.upsglam.client;

import ec.edu.ups.upsglam.config.HttpProperties;
import ec.edu.ups.upsglam.config.ProcessingProperties;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.test.StepVerifier;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SupabaseStorageClientTest {

    private final UUID userId = UUID.randomUUID();

    private final UUID imageId = UUID.randomUUID();

    private final UUID jobId = UUID.randomUUID();

    private final SupabaseStorageClient client =
            new SupabaseStorageClient(

                    WebClient.builder()

                            .exchangeFunction(request -> {

                                throw new AssertionError(
                                        "No debe realizar solicitudes HTTP"
                                );
                            })

                            .build(),

                    new HttpProperties(
                            5000,
                            30,
                            120
                    ),

                    new ProcessingProperties(
                            20971520L,
                            52428800L,
                            4096,
                            4096,
                            2
                    )
            );

    // 01 - Ruta JPEG

    @Test
    void generatesJpegPath() {

        assertEquals(

                userId + "/" + imageId + "/original.jpg",

                client.originalPath(
                        userId,
                        imageId,
                        "jpg"
                )
        );
    }

    // 02 - Ruta PNG

    @Test
    void generatesPngPath() {

        assertEquals(

                userId + "/" + imageId + "/original.png",

                client.originalPath(
                        userId,
                        imageId,
                        "png"
                )
        );
    }

    // 03 - Ruta del resultado

    @Test
    void generatesProcessedPath() {

        assertEquals(

                userId + "/" + jobId + "/result.png",

                client.processedPath(
                        userId,
                        jobId
                )
        );
    }

    // 04 - Extension invalida

    @Test
    void rejectsInvalidExtension() {

        assertThrows(

                IllegalArgumentException.class,

                () -> client.originalPath(
                        userId,
                        imageId,
                        "gif"
                )
        );
    }

    // 05 - Intento de manipulacion de ruta

    @Test
    void rejectsPathTraversal() {

        assertThrows(

                IllegalArgumentException.class,

                () -> client.originalPath(
                        userId,
                        imageId,
                        "../../result.png"
                )
        );
    }

    // 06 - Usuario nulo

    @Test
    void rejectsNullUser() {

        assertThrows(

                IllegalArgumentException.class,

                () -> client.originalPath(
                        null,
                        imageId,
                        "jpg"
                )
        );
    }

    // 07 - Identificador de imagen nulo

    @Test
    void rejectsNullImageId() {

        assertThrows(

                IllegalArgumentException.class,

                () -> client.originalPath(
                        userId,
                        null,
                        "jpg"
                )
        );
    }

    // 08 - Identificador de procesamiento nulo

    @Test
    void rejectsNullJobId() {

        assertThrows(

                IllegalArgumentException.class,

                () -> client.processedPath(
                        userId,
                        null
                )
        );
    }

    // 09 - Imagen original vacia

    @Test
    void rejectsEmptyOriginal() {

        StepVerifier.create(

                client.uploadOriginal(

                        userId,

                        imageId,

                        "jpg",

                        MediaType.IMAGE_JPEG,

                        new byte[0]
                )

        ).expectError(
                IllegalArgumentException.class
        ).verify();
    }

    // 10 - Imagen original demasiado grande

    @Test
    void rejectsOversizedOriginal() {

        StepVerifier.create(

                client.uploadOriginal(

                        userId,

                        imageId,

                        "png",

                        MediaType.IMAGE_PNG,

                        new byte[20971521]
                )

        ).expectError(
                IllegalArgumentException.class
        ).verify();
    }

    // 11 - Tipo MIME incorrecto

    @Test
    void rejectsIncorrectMime() {

        StepVerifier.create(

                client.uploadOriginal(

                        userId,

                        imageId,

                        "jpg",

                        MediaType.IMAGE_PNG,

                        new byte[]{1, 2, 3}
                )

        ).expectError(
                IllegalArgumentException.class
        ).verify();
    }

    // 12 - Resultado vacio

    @Test
    void rejectsEmptyProcessedImage() {

        StepVerifier.create(

                client.uploadProcessed(

                        userId,

                        jobId,

                        new byte[0]
                )

        ).expectError(
                IllegalArgumentException.class
        ).verify();
    }

    // 13 - Resultado demasiado grande

    @Test
    void rejectsOversizedProcessedImage() {

        StepVerifier.create(

                client.uploadProcessed(

                        userId,

                        jobId,

                        new byte[52428801]
                )

        ).expectError(
                IllegalArgumentException.class
        ).verify();
    }

    // 14 - Separacion de rutas entre usuarios

    @Test
    void separatesUserPaths() {

        UUID anotherUser = UUID.randomUUID();

        assertNotEquals(

                client.originalPath(
                        userId,
                        imageId,
                        "jpg"
                ),

                client.originalPath(
                        anotherUser,
                        imageId,
                        "jpg"
                )
        );

        assertNotEquals(

                client.processedPath(
                        userId,
                        jobId
                ),

                client.processedPath(
                        anotherUser,
                        jobId
                )
        );
    }
}
