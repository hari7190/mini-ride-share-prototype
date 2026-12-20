package foo.hari.rideshare.charging.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;

@Component
public class PaymentGateway {

    private record ChargeRequest(long amountCents, String currency) {}

    private record ChargeReply(String id, String status, String reason) {}

    private final RestClient client;

    public PaymentGateway(
            RestClient.Builder builder,
            @Value("${app.gateway.url}") String url,
            @Value("${app.gateway.connect-timeout}") Duration connectTimeout,
            @Value("${app.gateway.read-timeout}") Duration readTimeout) {
        var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(connectTimeout)
            .build());
        requestFactory.setReadTimeout(readTimeout);
        this.client = builder.baseUrl(url).requestFactory(requestFactory).build();
    }

    /**
     * Charges once per idempotency key, however often this is called with it.
     *
     * @throws GatewayUnavailableException if the outcome is unknown. Try again with the same key.
     */
    public GatewayResult charge(String idempotencyKey, BigDecimal amount, String currency) {
        ChargeReply reply;
        try {
            reply = client.post()
                .uri("/charges")
                .header("Idempotency-Key", idempotencyKey)
                .body(new ChargeRequest(amount.movePointRight(2).longValueExact(), currency))
                .retrieve()
                .onStatus(status -> status.value() == 402, (request, response) -> { }) // a decline is an answer too
                .body(ChargeReply.class);
        } catch (RestClientException e) {
            throw new GatewayUnavailableException(e.getMessage(), e);
        }
        if (reply != null && reply.id() != null && "succeeded".equals(reply.status())) {
            return new GatewayResult(true, reply.id(), null);
        }
        if (reply != null && reply.id() != null && "declined".equals(reply.status())) {
            return new GatewayResult(false, reply.id(), reply.reason());
        }
        throw new GatewayUnavailableException("Unexpected reply: " + reply, null);
    }
}
