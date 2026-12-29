package com.aque.pluggy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class PluggyClientTest {

    private static final String BASE_URL = "https://pluggy.test";
    private static final String CLIENT_ID = "client-id-ficticio";
    private static final String CLIENT_SECRET = "segredo-ficticio-123";
    private static final String API_KEY = "api-key-ficticia-456";
    private static final String ITEM_ID = "11111111-1111-1111-1111-111111111111";

    private MockRestServiceServer server;
    private PluggyClient client;
    private final MutableClock clock = new MutableClock(Instant.parse("2026-03-31T10:00:00Z"));

    @BeforeEach
    void setup() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PluggyClient(builder, BASE_URL, CLIENT_ID, CLIENT_SECRET, clock);
    }

    @Test
    void fetch_apiKeyAlemDe100Minutos_autenticaDeNovo() {
        expectAuth(ExpectedCount.once());
        expectEmptyAccountsPage();
        expectAuth(ExpectedCount.once());
        expectEmptyAccountsPage();

        client.fetchAccounts(ITEM_ID);
        clock.advance(Duration.ofMinutes(101));
        client.fetchAccounts(ITEM_ID);

        server.verify();
    }

    @Test
    void fetch_paginaRespondendo401_autenticaDeNovoERepeteAPagina() {
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/accounts?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        expectAuth(ExpectedCount.once());
        expectEmptyAccountsPage();

        List<PluggyAccount> accounts = client.fetchAccounts(ITEM_ID);

        assertThat(accounts).isEmpty();
        server.verify();
    }

    @Test
    void fetch_paginaRespondendo401DuasVezes_lancaPluggyExceptionComOStatus() {
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/accounts?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/accounts?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> client.fetchAccounts(ITEM_ID))
                .isInstanceOf(PluggyException.class)
                .extracting("code").isEqualTo("HTTP_401");
        server.verify();
    }

    @Test
    void fetch_duasChamadas_autenticaUmaVezEReusaApiKey() {
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/investments?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andExpect(header("X-API-KEY", API_KEY))
                .andRespond(withSuccess(page(1, "[]"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + "/accounts?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andExpect(header("X-API-KEY", API_KEY))
                .andRespond(withSuccess(page(1, "[]"), MediaType.APPLICATION_JSON));

        client.fetchInvestments(ITEM_ID);
        client.fetchAccounts(ITEM_ID);

        server.verify();
    }

    @Test
    void fetchInvestments_variasPaginas_percorreTodas() {
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/investments?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withSuccess(page(2, "[{\"id\":\"inv-1\",\"name\":\"CDB FICTICIO\",\"balance\":10.5}]"),
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + "/investments?itemId=" + ITEM_ID + "&page=2&pageSize=500"))
                .andRespond(withSuccess(page(2, "[{\"id\":\"inv-2\",\"name\":\"LCI FICTICIA\",\"balance\":20}]"),
                        MediaType.APPLICATION_JSON));

        List<PluggyInvestment> investments = client.fetchInvestments(ITEM_ID);

        assertThat(investments).extracting(PluggyInvestment::id).containsExactly("inv-1", "inv-2");
        server.verify();
    }

    @Test
    void fetch_respostaDaPluggy_leIdEValorOriginal() {
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/investments?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withSuccess(page(1, "[{\"id\":\"inv-1\",\"balance\":10.5,\"amountOriginal\":10}]"),
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + "/accounts?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withSuccess(page(1, "[{\"id\":\"acc-1\",\"type\":\"BANK\",\"balance\":20}]"),
                        MediaType.APPLICATION_JSON));

        assertThat(client.fetchInvestments(ITEM_ID).getFirst().amountOriginal()).isEqualByComparingTo("10");
        assertThat(client.fetchAccounts(ITEM_ID).getFirst().id()).isEqualTo("acc-1");
        server.verify();
    }

    @Test
    void fetchAccounts_erro4xxComCode_lancaPluggyExceptionComOCode() {
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/accounts?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"USER_AUTHORIZATION_EXPIRED\",\"message\":\"detalhe " + API_KEY + "\"}"));

        assertThatThrownBy(() -> client.fetchAccounts(ITEM_ID))
                .isInstanceOf(PluggyException.class)
                .extracting("code").isEqualTo("USER_AUTHORIZATION_EXPIRED");
    }

    @Test
    void auth_erro4xxSemCode_lancaPluggyExceptionComStatusHttp() {
        server.expect(requestTo(BASE_URL + "/auth"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"message\":\"credencial invalida\"}"));

        assertThatThrownBy(() -> client.fetchAccounts(ITEM_ID))
                .isInstanceOf(PluggyException.class)
                .extracting("code").isEqualTo("HTTP_401");
    }

    @Test
    void fetchInvestments_erro5xx_lancaPluggyUnavailable() {
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/investments?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.fetchInvestments(ITEM_ID))
                .isInstanceOf(PluggyException.class)
                .extracting("code").isEqualTo("PLUGGY_UNAVAILABLE");
    }

    @Test
    void fetchInvestments_jsonInvalido_lancaPluggyUnavailable() {
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/investments?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withSuccess("isto não é json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchInvestments(ITEM_ID))
                .isInstanceOf(PluggyException.class)
                .extracting("code").isEqualTo("PLUGGY_UNAVAILABLE");
    }

    @Test
    void fetchAccounts_falha_mensagemNaoContemSecretNemApiKey() {
        expectAuth(ExpectedCount.once());
        server.expect(requestTo(BASE_URL + "/accounts?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"INVALID\",\"message\":\"" + API_KEY + " " + CLIENT_SECRET + "\"}"));

        assertThatThrownBy(() -> client.fetchAccounts(ITEM_ID))
                .isInstanceOf(PluggyException.class)
                .satisfies(e -> {
                    assertThat(e.getMessage()).doesNotContain(API_KEY).doesNotContain(CLIENT_SECRET);
                    assertThat(e.getCause()).isNull();
                });
    }

    private void expectAuth(ExpectedCount count) {
        server.expect(count, requestTo(BASE_URL + "/auth"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.clientId").value(CLIENT_ID))
                .andExpect(jsonPath("$.clientSecret").value(CLIENT_SECRET))
                .andRespond(withSuccess("{\"apiKey\":\"" + API_KEY + "\"}", MediaType.APPLICATION_JSON));
    }

    private void expectEmptyAccountsPage() {
        server.expect(requestTo(BASE_URL + "/accounts?itemId=" + ITEM_ID + "&page=1&pageSize=500"))
                .andExpect(header("X-API-KEY", API_KEY))
                .andRespond(withSuccess(page(1, "[]"), MediaType.APPLICATION_JSON));
    }

    private static String page(int totalPages, String results) {
        return "{\"total\":1,\"totalPages\":" + totalPages + ",\"page\":1,\"results\":" + results + "}";
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public Instant instant() {
            return instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
