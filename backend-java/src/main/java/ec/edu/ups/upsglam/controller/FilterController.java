
package ec.edu.ups.upsglam.controller;

import ec.edu.ups.upsglam.client.GpuClient;
import ec.edu.ups.upsglam.dto.GpuFiltersResponse;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/filters")
public class FilterController {

    private final GpuClient gpuClient;

    public FilterController(GpuClient gpuClient) {

        this.gpuClient = gpuClient;
    }

    @GetMapping
    public Mono<GpuFiltersResponse> getFilters() {

        return gpuClient.filters();
    }
}
