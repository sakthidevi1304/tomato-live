package tomato_live.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import tomato_live.auth.JwtTokenService;
import tomato_live.dispatch.DispatchJobRepository;
import tomato_live.dispatch.DispatchWorker;
import tomato_live.dispatch.RiderOfferRepository;
import tomato_live.dispatch.RiderOfferService;
import tomato_live.order.CreateOrderRequest;
import tomato_live.order.OrderIdempotencyRepository;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderService;
import tomato_live.order.OrderStatus;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderLocationRequest;
import tomato_live.rider.RiderLocationService;
import tomato_live.rider.RiderRepository;
import tomato_live.payment.PaymentTestSupport;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.dispatch.poll-interval-ms=60000", "app.tracking.heartbeat-ms=250"})
class OrderTrackingIntegrationTests {
    @LocalServerPort
    private int port;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private OrderService orderService;

    @Autowired
    private DispatchWorker dispatchWorker;

    @Autowired
    private RiderOfferService riderOfferService;

    @Autowired
    private RiderLocationService riderLocationService;

    @Autowired
    private OrderTrackingService trackingService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderIdempotencyRepository idempotencyRepository;

    @Autowired
    private DispatchJobRepository jobRepository;

    @Autowired
    private RiderOfferRepository offerRepository;

    @Autowired
    private RiderRepository riderRepository;

    @Autowired
    private RestaurantRepository restaurantRepository;

    private UUID testOrderId;
    private String testRestaurantId;
    private String testRiderId;

    @Test
    void authorizedCustomerReceivesOrderAndRiderUpdatesAndDisconnectIsCleanedUp() throws Exception {
        String customerId = UUID.randomUUID().toString();
        String restaurantId = UUID.randomUUID().toString();
        testRestaurantId = restaurantId;
        restaurantRepository.saveAndFlush(new RestaurantEntity(restaurantId, "Tracking restaurant",
                new BigDecimal("1.000000"), new BigDecimal("103.000000"), true));

        String riderId = UUID.randomUUID().toString();
        testRiderId = riderId;
        RiderEntity rider = new RiderEntity(riderId, "Tracking rider", 1);
        rider.updateLocation(new BigDecimal("1.010000"), new BigDecimal("103.010000"), Instant.now());
        riderRepository.saveAndFlush(rider);

        CreateOrderRequest createRequest = new CreateOrderRequest(restaurantId, List.of(
                new CreateOrderRequest.OrderItemRequest("Tracked meal", 1, new BigDecimal("8.50"))));
        testOrderId = orderService.createOrder(customerId, UUID.randomUUID().toString(), createRequest)
                .order().id();
        PaymentTestSupport.markPaidAndQueue(orderRepository, jobRepository, testOrderId);
        dispatchWorker.pollQueue();
        var offer = offerRepository.findCurrentByRiderId(riderId, Instant.now()).getFirst();
        riderOfferService.acceptOffer(riderId, offer.getId(), riderId);

        String customerToken = jwtTokenService.createToken(customerId, List.of("CUSTOMER"));
        String otherCustomerToken = jwtTokenService.createToken(
                UUID.randomUUID().toString(), List.of("CUSTOMER"));
        HttpClient client = HttpClient.newHttpClient();
        URI trackUri = URI.create("http://localhost:" + port + "/api/orders/" + testOrderId + "/track");
        HttpResponse<String> denied = client.send(HttpRequest.newBuilder(trackUri)
                        .header("Authorization", "Bearer " + otherCustomerToken)
                        .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                        .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(denied.statusCode()).isEqualTo(404);

        HttpResponse<InputStream> response = client.send(HttpRequest.newBuilder(trackUri)
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                        .GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);

        ExecutorService readerExecutor = Executors.newSingleThreadExecutor();
        try (InputStream stream = response.body()) {
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            assertThat(readEvent(reader, readerExecutor)).contains("event:order-status", "PLACED");
            assertThat(readEvent(reader, readerExecutor)).contains("event:rider-location", riderId,
                    "1.010000", "103.010000");

            String restaurantToken = jwtTokenService.createToken(restaurantId, List.of("RESTAURANT"));
            orderService.updateStatus(testOrderId, OrderStatus.ACCEPTED, jwtDecoder.decode(restaurantToken));
            assertThat(readEvent(reader, readerExecutor)).contains("event:order-status", "ACCEPTED");

            riderLocationService.updateLocation(riderId, riderId, false,
                    new RiderLocationRequest(new BigDecimal("1.020000"), new BigDecimal("103.030000")));
            assertThat(readEvent(reader, readerExecutor)).contains("event:rider-location", riderId,
                    "1.020000", "103.030000");
        } finally {
            readerExecutor.shutdownNow();
        }

        orderService.updateStatus(testOrderId, OrderStatus.READY,
                jwtDecoder.decode(jwtTokenService.createToken(restaurantId, List.of("RESTAURANT"))));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (trackingService.subscriberCount(testOrderId) > 0 && System.nanoTime() < deadline) {
            Thread.sleep(25);
        }
        assertThat(trackingService.subscriberCount(testOrderId)).isZero();
    }

    @AfterEach
    void removeTestRows() {
        if (testOrderId != null) {
            offerRepository.deleteAll(offerRepository.findAll().stream()
                    .filter(offer -> offer.getOrderId().equals(testOrderId)).toList());
            jobRepository.deleteAll(jobRepository.findAll().stream()
                    .filter(job -> job.getOrderId().equals(testOrderId)).toList());
            idempotencyRepository.deleteAll(idempotencyRepository.findAll().stream()
                    .filter(key -> testOrderId.equals(key.getOrderId())).toList());
            orderRepository.deleteById(testOrderId);
        }
        if (testRiderId != null) {
            riderRepository.deleteById(testRiderId);
        }
        if (testRestaurantId != null) {
            restaurantRepository.deleteById(testRestaurantId);
        }
    }

    private String readEvent(BufferedReader reader, ExecutorService executor) throws Exception {
        Future<String> event = executor.submit(() -> {
            StringBuilder output = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isEmpty()) {
                    output.append(line).append('\n');
                } else if (!output.isEmpty()) {
                    if (output.indexOf("event:") >= 0 || output.indexOf("data:") >= 0) {
                        return output.toString();
                    }
                    output.setLength(0);
                }
            }
            throw new IllegalStateException("SSE stream closed before the expected event arrived.");
        });
        return event.get(8, TimeUnit.SECONDS);
    }
}
