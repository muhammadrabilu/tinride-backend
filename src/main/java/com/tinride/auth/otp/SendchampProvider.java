package com.tinride.auth.otp;

import com.tinride.auth.AuthProperties;
import com.tinride.auth.OtpChannel;
import com.tinride.auth.otp.OtpDeliveryException.Kind;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sendchamp's verification API (POST /verification/create), for SMS and WhatsApp. We pass our own code as `token`, so
 * Sendchamp only delivers it; we never call /verification/confirm. With no sender set, Sendchamp uses the account's
 * default, which needs no approved sender ID or WhatsApp template.
 */
@Component
public class SendchampProvider implements OtpProvider {

    private final SendchampProperties properties;
    private final long codeMinutes;
    private final RestClient http;
    private final JsonMapper json = JsonMapper.builder().build();

    public SendchampProvider(SendchampProperties properties, AuthProperties auth) {
        this.properties = properties;
        this.codeMinutes = Math.max(1, auth.codeTtl().toMinutes());
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(factory).build();
    }

    @Override
    public String name() {
        return "sendchamp";
    }

    @Override
    public Set<OtpChannel> channels() {
        return Set.of(OtpChannel.SMS, OtpChannel.WHATSAPP);
    }

    @Override
    public String missingSetting() {
        return properties.apiKey() == null ? "SENDCHAMP_API_KEY" : null;
    }

    @Override
    public DeliveryReceipt send(String phoneNumber, String code, OtpChannel channel) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("channel", channel == OtpChannel.WHATSAPP ? "whatsapp" : "sms");
        String sender = channel == OtpChannel.WHATSAPP ? properties.whatsappSender() : properties.smsSender();
        if (sender != null) body.put("sender", sender);
        body.put("customer_mobile_number", phoneNumber.replaceFirst("^\\+", ""));
        body.put("token", code);
        body.put("token_type", "numeric");
        body.put("token_length", code.length());
        body.put("expiration_time", codeMinutes);
        body.put("meta_data", Map.of("first_name", "Tin Ride"));

        Reply reply;
        try {
            reply = http.post().uri("/verification/create")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .exchange((request, response) -> new Reply(response.getStatusCode().value(), read(response.getBody().readAllBytes())));
        } catch (ResourceAccessException e) {
            throw new OtpDeliveryException(Kind.RETRYABLE, "Sendchamp didn't answer: " + e.getMessage(), e);
        }
        return receipt(reply);
    }

    /** Sendchamp's reply → a receipt or the kind of failure. The reply echoes the code, so it's never logged whole. */
    private DeliveryReceipt receipt(Reply reply) {
        String message = reply.json().path("message").asString("") + " " + reply.json().path("error").asString("");
        message = message.trim();
        int status = reply.status();
        if (status >= 200 && status < 300) {
            if ("success".equalsIgnoreCase(reply.json().path("status").asString(""))) {
                return new DeliveryReceipt(name(), reply.json().path("data").path("reference").asString(null));
            }
            throw new OtpDeliveryException(Kind.RETRYABLE, "Sendchamp didn't accept the code: " + message);
        }
        String text = "Sendchamp " + status + ": " + message;
        if (status == 401) throw new OtpDeliveryException(Kind.MISCONFIGURED, text);
        if (status == 403) {
            throw new OtpDeliveryException(message.toLowerCase(Locale.ROOT).contains("fund") ? Kind.OUT_OF_FUNDS : Kind.MISCONFIGURED, text);
        }
        if (status == 400 || status == 404 || status == 422) throw new OtpDeliveryException(Kind.REJECTED, text);
        throw new OtpDeliveryException(Kind.RETRYABLE, text);
    }

    private JsonNode read(byte[] bytes) {
        try {
            return bytes.length == 0 ? json.createObjectNode() : json.readTree(bytes);
        } catch (RuntimeException e) {
            return json.createObjectNode();
        }
    }

    private record Reply(int status, JsonNode json) {
    }
}
