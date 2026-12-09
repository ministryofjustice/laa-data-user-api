package uk.gov.justice.laa.datauserapi.security.opa;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import uk.gov.justice.laa.datauserapi.config.CorrelationIdFilter;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OpaAuthorizationProperties.class)
public class OpaRestClientConfiguration {

    @Bean
    RestClient opaRestClient(
            RestClient.Builder builder,
            @Value("${app.opa.base-url:http://localhost:8181}") URI baseUrl) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(2));
        return builder.baseUrl(baseUrl.toString())
                .requestFactory(requestFactory)
                // Forward the inbound request's correlation ID to OPA so its decision logs
                // (configured with decision_logs.request_context.http.headers) can be joined
                // with the application's own structured logs for the same request.
                .defaultRequest(request -> {
                    String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
                    if (correlationId != null) {
                        request.header(CorrelationIdFilter.HEADER_NAME, correlationId);
                    }
                })
                .build();
    }
}
