package com.tinride.auth.otp;

import com.tinride.auth.OtpChannel;
import com.tinride.auth.OtpSender;
import com.tinride.common.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * The one place that decides who delivers a login code: the providers in tinride.otp.sms / tinride.otp.whatsapp, in
 * order, then SMS when WhatsApp couldn't deliver. The routes are checked at start-up, so a typo or a missing key
 * stops the server instead of every login.
 */
@Component
public class OtpRouter implements OtpSender {

    private static final Logger log = LoggerFactory.getLogger(OtpRouter.class);
    private static final Duration ALERT_EVERY = Duration.ofHours(1);

    private final Map<OtpChannel, List<OtpProvider>> routes = new LinkedHashMap<>();
    private final boolean whatsappFallsBackToSms;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final Map<String, Instant> lastAlert = new ConcurrentHashMap<>();

    public OtpRouter(List<OtpProvider> providers, OtpProperties properties, Environment environment,
                     ApplicationEventPublisher events, Clock clock) {
        this.whatsappFallsBackToSms = properties.whatsappFallsBackToSms();
        this.events = events;
        this.clock = clock;
        Map<String, OtpProvider> byName = new LinkedHashMap<>();
        providers.forEach(p -> byName.put(p.name(), p));
        boolean prod = Arrays.asList(environment.getActiveProfiles()).contains("prod");
        routes.put(OtpChannel.SMS, route("tinride.otp.sms", properties.sms(), OtpChannel.SMS, byName, prod));
        routes.put(OtpChannel.WHATSAPP, route("tinride.otp.whatsapp", properties.whatsapp(), OtpChannel.WHATSAPP, byName, prod));
    }

    private static List<OtpProvider> route(String setting, List<String> names, OtpChannel channel, Map<String, OtpProvider> byName,
                                           boolean prod) {
        // Compose passes an unset OTP_SMS as "", which beats the properties' default, so an empty setting means the default
        if (names.isEmpty()) names = List.of(prod ? "sendchamp" : "log");
        List<OtpProvider> route = new ArrayList<>();
        for (String name : names) {
            OtpProvider p = byName.get(name);
            if (p == null) {
                throw new IllegalStateException(setting + " names \"" + name + "\", which isn't a provider. Known: " + byName.keySet() + ".");
            }
            if (!p.channels().contains(channel)) {
                throw new IllegalStateException(setting + ": " + name + " can't send by " + channel.label() + ".");
            }
            if (p.missingSetting() != null) {
                throw new IllegalStateException(setting + " uses " + name + ", but " + p.missingSetting() + " isn't set in .env.");
            }
            if (prod && name.equals("log")) {
                throw new IllegalStateException(setting + " uses \"log\" in prod: codes would only be written to the log.");
            }
            route.add(p);
        }
        return List.copyOf(route);
    }

    @Override
    public OtpChannel send(String phoneNumber, String code, OtpChannel channel) {
        Outcome first = deliver(channel, phoneNumber, code);
        if (first == Outcome.SENT) return channel;
        if (channel == OtpChannel.WHATSAPP && whatsappFallsBackToSms) {
            log.info("No WhatsApp provider delivered to {}; trying SMS", mask(phoneNumber));
            Outcome sms = deliver(OtpChannel.SMS, phoneNumber, code);
            if (sms == Outcome.SENT) return OtpChannel.SMS;
            first = sms;
        }
        if (first == Outcome.REJECTED) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "We couldn't send a code to this number. Check it, or choose the other way to get your code.");
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "We couldn't send your code. Try again in a minute.");
    }

    private enum Outcome { SENT, REJECTED, FAILED }

    private Outcome deliver(OtpChannel channel, String phoneNumber, String code) {
        for (OtpProvider provider : routes.get(channel)) {
            try {
                DeliveryReceipt receipt = provider.send(phoneNumber, code, channel);
                log.info("Login code for {} sent by {} via {} (ref {})", mask(phoneNumber), channel.label(), provider.name(), receipt.reference());
                return Outcome.SENT;
            } catch (OtpDeliveryException e) {
                log.warn("{} couldn't send a code by {} to {} ({}): {}", provider.name(), channel.label(), mask(phoneNumber), e.kind(), e.getMessage());
                if (e.kind() == OtpDeliveryException.Kind.OUT_OF_FUNDS || e.kind() == OtpDeliveryException.Kind.MISCONFIGURED) {
                    alert(provider.name(), e.kind());
                }
                // The number itself was refused: another provider of this channel won't do better
                if (e.kind() == OtpDeliveryException.Kind.REJECTED) return Outcome.REJECTED;
            } catch (RuntimeException e) {
                log.error("{} failed sending a code by {} to {}", provider.name(), channel.label(), mask(phoneNumber), e);
            }
        }
        return Outcome.FAILED;
    }

    /** Once an hour per provider, so HQ hears of it without a push for every login. */
    private void alert(String provider, OtpDeliveryException.Kind kind) {
        Instant now = clock.instant();
        Instant last = lastAlert.get(provider);
        if (last != null && last.plus(ALERT_EVERY).isAfter(now)) return;
        lastAlert.put(provider, now);
        log.error("Login codes: {} needs attention ({}). Codes go by the next provider, if any.", provider, kind);
        events.publishEvent(new OtpEvents.ProviderNeedsAttention(provider, kind));
    }

    /** +2348031234567 → 234803****567: enough to match a support call, not enough to read the number. */
    static String mask(String phoneNumber) {
        String digits = phoneNumber.replaceAll("\\D", "");
        if (digits.length() < 10) return "****";
        return digits.substring(0, 6) + "****" + digits.substring(digits.length() - 3);
    }
}
