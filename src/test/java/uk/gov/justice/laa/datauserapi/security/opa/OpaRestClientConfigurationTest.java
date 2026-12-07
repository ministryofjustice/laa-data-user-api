package uk.gov.justice.laa.datauserapi.security.opa;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.client.RestClient;
import uk.gov.justice.laa.datauserapi.config.CorrelationIdFilter;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class OpaRestClientConfigurationTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        MDC.remove(CorrelationIdFilter.MDC_KEY);
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void addsCorrelationIdHeaderFromMdcToOutgoingOpaRequests() throws IOException {
        AtomicReference<List<String>> receivedHeader = new AtomicReference<>(List.of());
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1/data/authz/allow", exchange -> {
            receivedHeader.set(exchange.getRequestHeaders().get(CorrelationIdFilter.HEADER_NAME));
            byte[] body = "{\"result\":true}".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        MDC.put(CorrelationIdFilter.MDC_KEY, "test-correlation-id");
        RestClient restClient = new OpaRestClientConfiguration()
                .opaRestClient(RestClient.builder(), URI.create("http://localhost:" + server.getAddress().getPort()));

        restClient.post().uri("/v1/data/authz/allow").retrieve().toBodilessEntity();

        assertThat(receivedHeader.get()).containsExactly("test-correlation-id");
    }

    @Test
    void omitsCorrelationIdHeaderWhenMdcIsEmpty() throws IOException {
        AtomicReference<List<String>> receivedHeader = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1/data/authz/allow", exchange -> {
            receivedHeader.set(exchange.getRequestHeaders().get(CorrelationIdFilter.HEADER_NAME));
            byte[] body = "{\"result\":true}".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        RestClient restClient = new OpaRestClientConfiguration()
                .opaRestClient(RestClient.builder(), URI.create("http://localhost:" + server.getAddress().getPort()));

        restClient.post().uri("/v1/data/authz/allow").retrieve().toBodilessEntity();

        assertThat(receivedHeader.get()).isNull();
    }
}
