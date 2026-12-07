
package ec.edu.ups.upsglam.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.reactive.server.WebTestClient;

class SystemControllerTest {

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient
                .bindToController(new SystemController())
                .build();
    }

    @Test
    void debeRetornarEstadoCorrecto() {

        webTestClient.get()
                .uri("/api/v1/system/status")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.application").isEqualTo("UPSGlam")
                .jsonPath("$.service").isEqualTo("backend-java")
                .jsonPath("$.status").isEqualTo("UP")
                .jsonPath("$.version").isEqualTo("1.0.0")
                .jsonPath("$.framework").isEqualTo("Spring WebFlux")
                .jsonPath("$.reactive").isEqualTo(true)
                .jsonPath("$.timestamp").isNotEmpty();
    }

    @Test
    void debeRetornar404ParaRutaInexistente() {

        webTestClient.get()
                .uri("/api/v1/system/inexistente")
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void debeRechazarMetodoPost() {

        webTestClient.post()
                .uri("/api/v1/system/status")
                .exchange()
                .expectStatus().isEqualTo(405);
    }
}
