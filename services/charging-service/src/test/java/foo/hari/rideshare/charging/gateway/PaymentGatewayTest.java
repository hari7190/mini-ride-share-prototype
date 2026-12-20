package foo.hari.rideshare.charging.gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Talks to a real HTTP server, as the failures that matter happen on the wire. */
class PaymentGatewayTest {

    private HttpServer server;
    private PaymentGateway gateway;
    private int status = 200;
    private String reply = "{\"id\":\"ch_1\",\"status\":\"succeeded\",\"amountCents\":1187}";
    private boolean dropConnection;
    private long delayMillis;
    private String lastKey;
    private String lastBody;
    private final AtomicInteger requests = new AtomicInteger();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/charges", exchange -> {
            requests.incrementAndGet();
            lastKey = exchange.getRequestHeaders().getFirst("Idempotency-Key");
            lastBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (!dropConnection) {
                byte[] body = reply.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        gateway = new PaymentGateway(RestClient.builder(), "http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofMillis(500));
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsTheAmountInCentsWithTheKey() {
        assertEquals(new GatewayResult(true, "ch_1", null), charge());
        assertEquals("payment-1", lastKey);
        assertEquals("{\"amountCents\":1187,\"currency\":\"CAD\"}", lastBody);
    }

    @Test
    void declineIsAnAnswer() {
        status = 402;
        reply = "{\"id\":\"ch_1\",\"status\":\"declined\",\"reason\":\"card_declined\"}";
        assertEquals(new GatewayResult(false, "ch_1", "card_declined"), charge());
    }

    @Test
    void errorsAreNotAnAnswer() {
        for (int code : new int[] {400, 422, 500, 503}) {
            status = code;
            assertThrows(GatewayUnavailableException.class, this::charge, "status " + code);
        }
    }

    @Test
    void unexpectedRepliesAreNotAnAnswer() {
        for (String body : new String[] {"", "{}", "oops", "{\"id\":\"ch_1\",\"status\":\"processing\"}"}) {
            reply = body;
            assertThrows(GatewayUnavailableException.class, this::charge, "reply " + body);
        }
    }

    @Test
    void lostReplyIsNotAnAnswerAndIsNotRepeatedSilently() {
        dropConnection = true;
        assertThrows(GatewayUnavailableException.class, this::charge);
        assertEquals(1, requests.get());
    }

    @Test
    void slowReplyIsNotAnAnswer() {
        delayMillis = 1500;
        assertThrows(GatewayUnavailableException.class, this::charge);
    }

    @Test
    void unreachableGatewayIsNotAnAnswer() {
        server.stop(0);
        assertThrows(GatewayUnavailableException.class, this::charge);
    }

    private GatewayResult charge() {
        return gateway.charge("payment-1", new BigDecimal("11.87"), "CAD");
    }
}
