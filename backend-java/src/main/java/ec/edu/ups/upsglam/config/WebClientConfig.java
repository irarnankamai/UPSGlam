
package ec.edu.ups.upsglam.config;

import java.time.Duration;

import io.netty.channel.ChannelOption;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;

import org.springframework.web.reactive.function.client.WebClient;

import reactor.netty.http.client.HttpClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({
        SupabaseProperties.class,
        GpuProperties.class,
        ProcessingProperties.class,
        HttpProperties.class
})
public class WebClientConfig {

    private static final int MIB = 1024 * 1024;

    private final SupabaseProperties supabase;
    private final GpuProperties gpu;
    private final HttpProperties http;

    public WebClientConfig(
            SupabaseProperties supabase,
            GpuProperties gpu,
            HttpProperties http
    ) {
        this.supabase = supabase;
        this.gpu = gpu;
        this.http = http;
    }

    // =====================================================
    // CLIENTE SUPABASE AUTH
    // =====================================================

    @Bean("supabaseAuthWebClient")
    public WebClient supabaseAuthWebClient() {

        return createBuilder(
                supabase.url(),
                http.supabaseTimeoutSeconds(),
                1 * MIB
        )
                .defaultHeader(
                        "apikey",
                        supabase.publishableKey()
                )
                .defaultHeader(
                        HttpHeaders.ACCEPT,
                        MediaType.APPLICATION_JSON_VALUE
                )
                .build();
    }

    // =====================================================
    // CLIENTE SUPABASE SUJETO A RLS
    // =====================================================

    @Bean("supabaseUserWebClient")
    public WebClient supabaseUserWebClient() {

        return createBuilder(
                supabase.url(),
                http.supabaseTimeoutSeconds(),
                4 * MIB
        )
                .defaultHeader(
                        "apikey",
                        supabase.publishableKey()
                )
                .defaultHeader(
                        HttpHeaders.ACCEPT,
                        MediaType.APPLICATION_JSON_VALUE
                )
                .build();
    }

    // =====================================================
    // CLIENTE ADMINISTRATIVO SUPABASE
    // =====================================================

    @Bean("supabaseAdminWebClient")
    public WebClient supabaseAdminWebClient() {

        WebClient.Builder builder = createBuilder(
                supabase.url(),
                http.supabaseTimeoutSeconds(),
                52 * MIB
        )
                .defaultHeader(
                        "apikey",
                        supabase.secretKey()
                );

        // Compatibilidad con claves service_role JWT antiguas.
        // Las nuevas claves sb_secret no son tokens JWT.

        if (supabase.secretKey().startsWith("eyJ")) {

            builder.defaultHeader(
                    HttpHeaders.AUTHORIZATION,
                    "Bearer " + supabase.secretKey()
            );
        }

        return builder.build();
    }

    // =====================================================
    // CLIENTE INTERNO DEL SERVICIO GPU
    // =====================================================

    @Bean("gpuWebClient")
    public WebClient gpuWebClient() {

        return createBuilder(
                gpu.baseUrl(),
                http.gpuTimeoutSeconds(),
                72 * MIB
        )
                .defaultHeader(
                        "X-Internal-API-Key",
                        gpu.internalApiKey()
                )
                .defaultHeader(
                        HttpHeaders.ACCEPT,
                        MediaType.APPLICATION_JSON_VALUE
                )
                .build();
    }

    // =====================================================
    // CONFIGURACION HTTP COMUN
    // =====================================================

    private WebClient.Builder createBuilder(
            String baseUrl,
            int timeoutSeconds,
            int maxInMemoryBytes
    ) {

        HttpClient httpClient = HttpClient.create()

                .disableRetry(true)

                .option(
                        ChannelOption.CONNECT_TIMEOUT_MILLIS,
                        http.connectTimeoutMs()
                )

                .responseTimeout(
                        Duration.ofSeconds(timeoutSeconds)
                )

                .followRedirect(false);

        return WebClient.builder()

                .baseUrl(baseUrl)

                .clientConnector(
                        new ReactorClientHttpConnector(
                                httpClient
                        )
                )

                .codecs(configurer ->
                        configurer.defaultCodecs()
                                .maxInMemorySize(
                                        maxInMemoryBytes
                                )
                );
    }
}
