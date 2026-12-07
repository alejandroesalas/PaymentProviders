package com.aesalas.paymentlab.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
public class RestClientConfig {

    @Value("${app.rest-client.connect-timeout-ms}")
    private int connectTimeoutMs;

    @Value("${app.rest-client.read-timeout-ms}")
    private int readTimeoutMs;

    @Bean
    public RestClientCustomizer restClientCustomizer() {
        return builder -> builder.requestFactory(clientHttpRequestFactory());
    }

    @Bean
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder().requestFactory(clientHttpRequestFactory());
    }

    private SimpleClientHttpRequestFactory clientHttpRequestFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return factory;
    }
}
