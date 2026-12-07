
package ec.edu.ups.upsglam.controller;

import java.time.Instant;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/system")
public class SystemController {

    @GetMapping("/status")
    public Mono<Map<String, Object>> status() {

        return Mono.fromSupplier(() -> Map.<String, Object>of(
                "application", "UPSGlam",
                "service", "backend-java",
                "status", "UP",
                "version", "1.0.0",
                "framework", "Spring WebFlux",
                "reactive", true,
                "timestamp", Instant.now().toString()
        ));
    }
}
