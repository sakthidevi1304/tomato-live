package tomato_live.payment;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tomato_live.common.ApiException;
import tomato_live.dispatch.DispatchJobEntity;
import tomato_live.dispatch.DispatchJobRepository;
import tomato_live.order.OrderStatus;
import tomato_live.order.OrderEntity;
import tomato_live.order.OrderRepository;
import tomato_live.order.PaymentStatus;

@Service
public class PaymentWebhookService {
    private static final Pattern SIGNATURE_PATTERN =
            Pattern.compile("^t=([0-9]+),v1=([0-9a-fA-F]{64})$");

    private final String secret;
    private final long maxClockSkewSeconds;
    private final ObjectMapper objectMapper;
    private final PaymentWebhookRequestRepository requestRepository;
    private final PaymentWebhookEventRepository eventRepository;
    private final OrderRepository orderRepository;
    private final DispatchJobRepository dispatchJobRepository;

    public PaymentWebhookService(
            @Value("${app.payment.webhook.secret}") String secret,
            @Value("${app.payment.webhook.max-clock-skew-seconds:300}") long maxClockSkewSeconds,
            ObjectMapper objectMapper,
            PaymentWebhookRequestRepository requestRepository,
            PaymentWebhookEventRepository eventRepository,
            OrderRepository orderRepository,
            DispatchJobRepository dispatchJobRepository) {
        if (!StringUtils.hasText(secret)) {
            throw new IllegalStateException("PAYMENT_WEBHOOK_SECRET must be configured.");
        }
        this.secret = secret;
        this.maxClockSkewSeconds = maxClockSkewSeconds;
        this.objectMapper = objectMapper;
        this.requestRepository = requestRepository;
        this.eventRepository = eventRepository;
        this.orderRepository = orderRepository;
        this.dispatchJobRepository = dispatchJobRepository;
    }

    @Transactional
    public PaymentWebhookResponse process(String signatureHeader, byte[] rawBody) {
        VerifiedSignature verified = verifySignature(signatureHeader, rawBody);
        ParsedEvent event = parseEvent(rawBody);
        String requestFingerprint = sha256(verified.timestamp() + ":" + verified.signatureHex().toLowerCase());

        if (requestRepository.claim(requestFingerprint) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "Webhook request was already received.");
        }
        String payloadHash = sha256(rawBody);
        if (eventRepository.claim(event.eventId(), event.orderId(), event.eventType(), payloadHash) == 0) {
            String storedPayloadHash = eventRepository.findPayloadHashByEventId(event.eventId())
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT,
                            "Webhook event could not be verified as a duplicate."));
            if (!MessageDigest.isEqual(
                    payloadHash.getBytes(StandardCharsets.US_ASCII),
                    storedPayloadHash.getBytes(StandardCharsets.US_ASCII))) {
                throw new ApiException(HttpStatus.CONFLICT,
                        "Webhook event ID was already used with a different payload.");
            }
            return new PaymentWebhookResponse(event.eventId(), true, "DUPLICATE");
        }

        OrderEntity order = orderRepository.findByIdForUpdate(event.orderId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order was not found."));
        if (order.getPaymentStatus() != PaymentStatus.PENDING) {
            throw new ApiException(HttpStatus.CONFLICT, "Order payment is already final.");
        }
        order.setPaymentStatus(event.paymentStatus());
        if (event.paymentStatus() == PaymentStatus.SUCCEEDED
                && order.getStatus() != OrderStatus.CANCELLED
                && order.getStatus() != OrderStatus.DELIVERED) {
            dispatchJobRepository.findByOrderIdForUpdate(order.getId())
                    .orElseGet(() -> dispatchJobRepository.save(new DispatchJobEntity(order.getId())));
        }
        return new PaymentWebhookResponse(event.eventId(), false, event.paymentStatus().name());
    }

    private VerifiedSignature verifySignature(String header, byte[] rawBody) {
        Matcher matcher = header == null ? null : SIGNATURE_PATTERN.matcher(header);
        if (matcher == null || !matcher.matches()) {
            throw invalidSignature();
        }

        long timestamp;
        try {
            timestamp = Long.parseLong(matcher.group(1));
        } catch (NumberFormatException exception) {
            throw invalidSignature();
        }
        long now = Instant.now().getEpochSecond();
        if (timestamp <= 0 || timestamp < now - maxClockSkewSeconds
                || timestamp > now + maxClockSkewSeconds) {
            throw invalidSignature();
        }

        String suppliedHex = matcher.group(2);
        byte[] supplied;
        try {
            supplied = HexFormat.of().parseHex(suppliedHex);
        } catch (IllegalArgumentException exception) {
            throw invalidSignature();
        }
        byte[] prefix = (timestamp + ".").getBytes(StandardCharsets.UTF_8);
        byte[] signedPayload = ByteBuffer.allocate(prefix.length + rawBody.length)
                .put(prefix).put(rawBody).array();
        byte[] expected;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            expected = mac.doFinal(signedPayload);
        } catch (Exception exception) {
            throw new IllegalStateException("Webhook signature verification is unavailable.");
        }
        if (!MessageDigest.isEqual(expected, supplied)) {
            throw invalidSignature();
        }
        return new VerifiedSignature(timestamp, suppliedHex);
    }

    private ParsedEvent parseEvent(byte[] rawBody) {
        final JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (Exception exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Webhook body must be valid JSON.");
        }
        if (root == null || !root.isObject()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Webhook body must be a JSON object.");
        }
        String eventId = text(root, "event_id");
        String eventType = text(root, "event_type");
        String orderIdText = text(root, "order_id");
        if (eventId == null || eventId.isBlank() || eventId.length() > 128
                || eventType == null || eventType.isBlank() || orderIdText == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Webhook body requires event_id, event_type, and order_id.");
        }
        PaymentStatus paymentStatus = switch (eventType) {
            case "payment.succeeded", "payment_intent.succeeded" -> PaymentStatus.SUCCEEDED;
            case "payment.failed", "payment_intent.payment_failed" -> PaymentStatus.FAILED;
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Unsupported payment event type.");
        };
        try {
            return new ParsedEvent(eventId, eventType, java.util.UUID.fromString(orderIdText), paymentStatus);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "order_id must be a UUID.");
        }
    }

    private String text(JsonNode root, String field) {
        JsonNode value = root.get(field);
        return value == null || !value.isTextual() ? null : value.asText();
    }

    private String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    private String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private ApiException invalidSignature() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Invalid or expired webhook signature.");
    }

    private record VerifiedSignature(long timestamp, String signatureHex) {
    }

    private record ParsedEvent(String eventId, String eventType, java.util.UUID orderId,
                               PaymentStatus paymentStatus) {
    }
}
