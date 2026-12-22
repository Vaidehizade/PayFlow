package com.payflow.rag.config;

import org.springframework.boot.web.client.ClientHttpRequestFactories;
import org.springframework.boot.web.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Spring AI's Ollama autoconfiguration (OllamaApiAutoConfiguration#ollamaApi) builds its client
 * from whichever RestClient.Builder bean is in the context, falling back to a bare
 * RestClient.builder() only if none exists. The default factory's read timeout (a few seconds)
 * is sized for a hosted API responding in well under a second — nowhere near enough for
 * CPU-only inference on a multi-paragraph grounding prompt. This bean replaces it with a much
 * longer one; a slow-but-correct answer beats a fast timeout.
 *
 * (Spring Boot 3.4 added a one-line `spring.http.client.read-timeout` property for exactly this;
 * we're pinned to 3.3.5 via spring-boot-starter-parent, where the equivalent is this explicit
 * ClientHttpRequestFactorySettings bean.)
 */
@Configuration
public class RestClientTimeoutConfig {

    @Bean
    public RestClient.Builder restClientBuilder() {
        ClientHttpRequestFactorySettings settings = ClientHttpRequestFactorySettings.DEFAULTS
                .withConnectTimeout(Duration.ofSeconds(30))
                .withReadTimeout(Duration.ofMinutes(5));
        ClientHttpRequestFactory factory = ClientHttpRequestFactories.get(settings);
        return RestClient.builder().requestFactory(factory);
    }
}
