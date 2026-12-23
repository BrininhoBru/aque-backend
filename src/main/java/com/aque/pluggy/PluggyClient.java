package com.aque.pluggy;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Cliente só-leitura da API da Pluggy: autenticação, investimentos e contas de um item. */
@Slf4j
@Component
public class PluggyClient {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    // a apiKey vale 2h; renovar antes evita usar uma chave expirando no meio da sincronização
    private static final Duration API_KEY_TTL = Duration.ofMinutes(100);
    private static final int PAGE_SIZE = 500;
    private static final String API_KEY_HEADER = "X-API-KEY";

    private final RestClient restClient;
    private final String clientId;
    private final String clientSecret;
    private final Clock clock;

    private String apiKey;
    private Instant apiKeyExpiresAt = Instant.MIN;

    @Autowired
    public PluggyClient(@Value("${app.pluggy.base-url}") String baseUrl,
                        @Value("${app.pluggy.client-id}") String clientId,
                        @Value("${app.pluggy.client-secret}") String clientSecret,
                        Clock clock) {
        this(RestClient.builder().requestFactory(requestFactory()), baseUrl, clientId, clientSecret, clock);
    }

    PluggyClient(RestClient.Builder builder, String baseUrl, String clientId, String clientSecret, Clock clock) {
        this.restClient = builder.baseUrl(baseUrl).build();
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.clock = clock;
    }

    public List<PluggyInvestment> fetchInvestments(String itemId) {
        return fetchAll("/investments", itemId, new ParameterizedTypeReference<Page<PluggyInvestment>>() {
        });
    }

    public List<PluggyAccount> fetchAccounts(String itemId) {
        return fetchAll("/accounts", itemId, new ParameterizedTypeReference<Page<PluggyAccount>>() {
        });
    }

    private <T> List<T> fetchAll(String path, String itemId, ParameterizedTypeReference<Page<T>> type) {
        String key = apiKey();
        List<T> results = new ArrayList<>();
        int page = 1;
        int totalPages;
        do {
            int current = page;
            Page<T> response = call(() -> restClient.get()
                    .uri(uri -> uri.path(path)
                            .queryParam("itemId", itemId)
                            .queryParam("page", current)
                            .queryParam("pageSize", PAGE_SIZE)
                            .build())
                    .header(API_KEY_HEADER, key)
                    .retrieve()
                    .body(type));
            if (response == null || response.results() == null) {
                throw new PluggyException(PluggyException.UNAVAILABLE);
            }
            results.addAll(response.results());
            totalPages = response.totalPages();
            page++;
        } while (page <= totalPages);
        return results;
    }

    // synchronized: job e endpoint nunca rodam juntos (lock do PluggySyncService), mas o
    // cache não deveria depender disso
    private synchronized String apiKey() {
        if (apiKey == null || !clock.instant().isBefore(apiKeyExpiresAt)) {
            AuthResponse response = call(() -> restClient.post()
                    .uri("/auth")
                    .body(new AuthRequest(clientId, clientSecret))
                    .retrieve()
                    .body(AuthResponse.class));
            if (response == null || response.apiKey() == null) {
                throw new PluggyException(PluggyException.UNAVAILABLE);
            }
            apiKey = response.apiKey();
            apiKeyExpiresAt = clock.instant().plus(API_KEY_TTL);
        }
        return apiKey;
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            if (!e.getStatusCode().is4xxClientError()) {
                throw new PluggyException(PluggyException.UNAVAILABLE);
            }
            throw new PluggyException(errorCode(e));
        } catch (RestClientException e) {
            // I/O, timeout e JSON inválido
            throw new PluggyException(PluggyException.UNAVAILABLE);
        }
    }

    private static String errorCode(RestClientResponseException e) {
        try {
            ErrorBody body = e.getResponseBodyAs(ErrorBody.class);
            if (body != null && body.code() instanceof String code && !code.isBlank()) {
                return code;
            }
        } catch (RuntimeException unreadable) {
            // corpo de erro ilegível: cai no código pelo status, que já diz o bastante
            log.debug("Corpo de erro da Pluggy ilegível (HTTP {})", e.getStatusCode().value());
        }
        return "HTTP_" + e.getStatusCode().value();
    }

    private static SimpleClientHttpRequestFactory requestFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT);
        factory.setReadTimeout(TIMEOUT);
        return factory;
    }

    private record AuthRequest(String clientId, String clientSecret) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AuthResponse(String apiKey) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Page<T>(int totalPages, List<T> results) {
    }

    // code é Object: só um code textual vira o código do erro; numérico ou ausente cai no status
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ErrorBody(Object code) {
    }
}
