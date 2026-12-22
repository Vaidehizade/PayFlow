package com.payflow.gateway;

import com.payflow.gateway.filter.EdgeCorrelationIdFilter;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EdgeCorrelationIdFilterTest {

    @Test
    void overwritesAClientSuppliedCorrelationIdWithAFreshOne() {
        EdgeCorrelationIdFilter filter = new EdgeCorrelationIdFilter();

        MockServerHttpRequest request = MockServerHttpRequest.get("/api/payments/123")
                .header(EdgeCorrelationIdFilter.HEADER, "attacker-supplied-id")
                .build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);

        GatewayFilterChain chain = mock(GatewayFilterChain.class);
        when(chain.filter(any())).thenAnswer(invocation -> {
            ServerWebExchange forwarded = invocation.getArgument(0);
            String forwardedHeader = forwarded.getRequest().getHeaders().getFirst(EdgeCorrelationIdFilter.HEADER);
            assertThat(forwardedHeader).isNotEqualTo("attacker-supplied-id");
            assertThat(forwardedHeader).isNotBlank();
            return Mono.empty();
        });

        filter.filter(exchange, chain).block();

        String responseHeader = exchange.getResponse().getHeaders().getFirst(EdgeCorrelationIdFilter.HEADER);
        assertThat(responseHeader).isNotEqualTo("attacker-supplied-id").isNotBlank();
    }
}
