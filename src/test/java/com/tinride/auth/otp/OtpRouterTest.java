package com.tinride.auth.otp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tinride.TestSupport;
import com.tinride.auth.OtpChannel;
import com.tinride.auth.otp.OtpDeliveryException.Kind;
import com.tinride.common.ApiException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** Who delivers a code, in what order, and what happens when they can't: all decided by OtpRouter alone. */
class OtpRouterTest {

    private static final String PHONE = "+2348031234567";

    /** A provider that fails with [failWith] (null: delivers), and remembers what it was asked to send. */
    static class Fake implements OtpProvider {
        final String name;
        final Set<OtpChannel> channels;
        Kind failWith;
        String missing;
        final List<OtpChannel> asked = new ArrayList<>();

        Fake(String name, OtpChannel... channels) {
            this.name = name;
            this.channels = Set.of(channels);
        }

        @Override public String name() { return name; }
        @Override public Set<OtpChannel> channels() { return channels; }
        @Override public String missingSetting() { return missing; }

        @Override
        public DeliveryReceipt send(String phoneNumber, String code, OtpChannel channel) {
            asked.add(channel);
            if (failWith != null) throw new OtpDeliveryException(failWith, name + " failed");
            return new DeliveryReceipt(name, name + "-ref");
        }
    }

    private final List<Object> events = new ArrayList<>();
    private final TestSupport.TestClock clock = new TestSupport.TestClock();

    private OtpRouter router(List<OtpProvider> providers, String sms, String whatsapp, String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return new OtpRouter(providers, new OtpProperties(List.of(sms.split(",")), List.of(whatsapp.split(",")), true),
                env, events::add, clock);
    }

    @Test
    void theFirstProviderThatDeliversWins() {
        Fake a = new Fake("a", OtpChannel.SMS), b = new Fake("b", OtpChannel.SMS), w = new Fake("w", OtpChannel.WHATSAPP);
        a.failWith = Kind.RETRYABLE;
        OtpRouter router = router(List.of(a, b, w), "a,b", "w");

        assertThat(router.send(PHONE, "123456", OtpChannel.SMS)).isEqualTo(OtpChannel.SMS);
        assertThat(a.asked).containsExactly(OtpChannel.SMS);
        assertThat(b.asked).containsExactly(OtpChannel.SMS);
        assertThat(w.asked).isEmpty();
    }

    @Test
    void aRefusedNumberIsNotTriedOnTheNextSmsProvider() {
        Fake a = new Fake("a", OtpChannel.SMS), b = new Fake("b", OtpChannel.SMS), w = new Fake("w", OtpChannel.WHATSAPP);
        a.failWith = Kind.REJECTED;
        OtpRouter router = router(List.of(a, b, w), "a,b", "w");

        assertThatThrownBy(() -> router.send(PHONE, "123456", OtpChannel.SMS))
                .isInstanceOf(ApiException.class).hasMessageContaining("couldn't send a code to this number");
        assertThat(b.asked).isEmpty();
    }

    @Test
    void whatsappFallsBackToSms() {
        Fake w = new Fake("w", OtpChannel.WHATSAPP), s = new Fake("s", OtpChannel.SMS);
        // No WhatsApp on this number
        w.failWith = Kind.REJECTED;
        OtpRouter router = router(List.of(w, s), "s", "w");

        assertThat(router.send(PHONE, "123456", OtpChannel.WHATSAPP)).isEqualTo(OtpChannel.SMS);
        assertThat(s.asked).containsExactly(OtpChannel.SMS);
    }

    @Test
    void whenNobodyDeliversTheUserIsToldToTryAgain() {
        Fake s = new Fake("s", OtpChannel.SMS, OtpChannel.WHATSAPP);
        s.failWith = Kind.RETRYABLE;
        OtpRouter router = router(List.of(s), "s", "s");

        assertThatThrownBy(() -> router.send(PHONE, "123456", OtpChannel.WHATSAPP))
                .isInstanceOf(ApiException.class).hasMessage("We couldn't send your code. Try again in a minute.");
        // WhatsApp, then SMS
        assertThat(s.asked).containsExactly(OtpChannel.WHATSAPP, OtpChannel.SMS);
    }

    @Test
    void hqIsAlertedOnceAnHourWhenAProviderRunsOutOfFunds() {
        Fake a = new Fake("a", OtpChannel.SMS, OtpChannel.WHATSAPP), b = new Fake("b", OtpChannel.SMS, OtpChannel.WHATSAPP);
        a.failWith = Kind.OUT_OF_FUNDS;
        OtpRouter router = router(List.of(a, b), "a,b", "a,b");

        router.send(PHONE, "123456", OtpChannel.SMS);
        router.send(PHONE, "123456", OtpChannel.SMS);
        assertThat(events).containsExactly(new OtpEvents.ProviderNeedsAttention("a", Kind.OUT_OF_FUNDS));

        clock.advance(Duration.ofMinutes(61));
        router.send(PHONE, "123456", OtpChannel.SMS);
        assertThat(events).hasSize(2);
    }

    @Test
    void aWrongRouteStopsTheServerAtStartUp() {
        Fake s = new Fake("s", OtpChannel.SMS);
        assertThatThrownBy(() -> router(List.of(s), "typo", "s")).hasMessageContaining("\"typo\", which isn't a provider");
        assertThatThrownBy(() -> router(List.of(s), "s", "s")).hasMessageContaining("can't send by WhatsApp");
        s.missing = "S_API_KEY";
        Fake w = new Fake("w", OtpChannel.WHATSAPP);
        assertThatThrownBy(() -> router(List.of(s, w), "s", "w")).hasMessageContaining("S_API_KEY isn't set");
    }

    @Test
    void anEmptySettingUsesTheLogOutsideProdAndSendchampInProd() {
        LogOtpProvider log = new LogOtpProvider();
        assertThat(router(List.of(log), "", "", "dev")).isNotNull();
        Fake sendchamp = new Fake("sendchamp", OtpChannel.SMS, OtpChannel.WHATSAPP);
        sendchamp.missing = "SENDCHAMP_API_KEY";
        assertThatThrownBy(() -> router(List.of(log, sendchamp), "", "", "prod")).hasMessageContaining("uses sendchamp");
    }

    @Test
    void prodRefusesTheLogProvider() {
        LogOtpProvider log = new LogOtpProvider();
        assertThatThrownBy(() -> router(List.of(log), "log", "log", "prod")).hasMessageContaining("\"log\" in prod");
        assertThat(router(List.of(log), "log", "log", "dev")).isNotNull();
    }

    @Test
    void theNumberIsMaskedInTheLog() {
        assertThat(OtpRouter.mask("+2348031234567")).isEqualTo("234803****567");
    }
}
