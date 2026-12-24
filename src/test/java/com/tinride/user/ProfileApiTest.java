package com.tinride.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.tinride.TestSupport;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** /users/me: profile details, buddy and photo (docs/api/users.md in the app repo). */
@SpringBootTest(properties = {
        "tinride.auth.jwt-secret=test-secret-test-secret-test-secret-0123",
        "tinride.photos.dir=target/test-photos",
        "tinride.photos.public-base-url=http://test.local:8080/",
})
@AutoConfigureMockMvc
@Import(TestSupport.class)
// Real codes (captured by TestSupport), not the dev profile's fixed one
@ActiveProfiles("test")
class ProfileApiTest {

    private static final AtomicInteger NEXT = new AtomicInteger(5000);

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired TestSupport.CapturedCodes codes;

    record Reply(int status, JsonNode body, MockHttpServletResponse raw) {
        String message() { return body.get("message").asString(); }
        JsonNode data() { return body.get("data"); }
    }

    private Reply call(RequestBuilder request) throws Exception {
        MockHttpServletResponse r = mvc.perform(request).andReturn().getResponse();
        return new Reply(r.getStatus(), json.readTree(r.getContentAsString()), r);
    }

    /** A new passenger's access token. */
    private String newPassenger() throws Exception {
        String phone = "+234905000" + NEXT.getAndIncrement();
        call(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "name", "Halima Ali", "phoneNumber", phone, "state", "Plateau", "localGovernment", "Jos North"))));
        Reply login = call(post("/auth/validate-otp").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(
                Map.of("phoneNumber", phone, "otp", codes.lastFor(phone), "deviceID", "d"))));
        return login.data().get("token").asString();
    }

    private Reply update(String token, String body) throws Exception {
        return call(put("/users/me").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private Reply upload(String token, byte[] bytes, String name) throws Exception {
        return call(multipart("/users/me/photo").file(new MockMultipartFile("file", name, "image/jpeg", bytes))
                .header("Authorization", "Bearer " + token));
    }

    /** The photo as the apps load it: by its URL, with no token. */
    private MockHttpServletResponse fetch(String url) throws Exception {
        return mvc.perform(get(url.replace("http://test.local:8080", ""))).andReturn().getResponse();
    }

    private static byte[] image(String format, int w, int h, boolean transparent) throws Exception {
        BufferedImage img = new BufferedImage(w, h, transparent ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.ORANGE);
        g.fillRect(0, 0, w / 2, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    @Test
    void detailsChangeOnlyWhereSent() throws Exception {
        String token = newPassenger();
        Reply r = update(token, """
                {"name": "  Halima Ali Musa ", "email": "Halima@Example.com", "localGovernment": "Jos South"}""");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.message()).isEqualTo("Profile saved.");
        assertThat(r.data().get("name").asString()).isEqualTo("Halima Ali Musa");
        assertThat(r.data().get("email").asString()).isEqualTo("halima@example.com");
        assertThat(r.data().get("localGovernment").asString()).isEqualTo("Jos South");
        assertThat(r.data().get("state").asString()).isEqualTo("Plateau");

        Reply buddy = update(token, """
                {"avatar": "fox"}""");
        assertThat(buddy.data().get("avatar").asString()).isEqualTo("fox");
        assertThat(buddy.data().get("name").asString()).isEqualTo("Halima Ali Musa");

        // The app's Save profile sends name and avatar, avatar null for initials
        Reply initials = update(token, """
                {"name": "Halima", "avatar": null}""");
        assertThat(initials.data().get("avatar").isNull()).isTrue();
        assertThat(initials.data().get("email").asString()).isEqualTo("halima@example.com");

        Reply me = call(get("/users/me").header("Authorization", "Bearer " + token));
        assertThat(me.data().get("name").asString()).isEqualTo("Halima");
    }

    @Test
    void detailsAreChecked() throws Exception {
        String token = newPassenger();
        assertThat(update(token, "{\"name\": \"  \"}").message()).isEqualTo("Enter your name.");
        assertThat(update(token, "{\"email\": \"not-an-email\"}").message()).isEqualTo("Enter an email address like name@example.com.");
        assertThat(update(token, "{\"avatar\": \"dragon\"}").message()).isEqualTo("Choose one of the buddies.");
        assertThat(update(token, "{\"state\": \"\"}").message()).isEqualTo("Choose your state.");
        Reply phone = update(token, "{\"phoneNumber\": \"08031234567\"}");
        assertThat(phone.status()).isEqualTo(400);
        assertThat(phone.message()).isEqualTo("Your phone number is your login, so it can't be changed here.");
    }

    @Test
    void photoIsResizedToASquareJpegAndServedWithoutAToken() throws Exception {
        String token = newPassenger();
        update(token, "{\"avatar\": \"bear\"}");
        Reply r = upload(token, image("png", 800, 400, true), "me.png");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.message()).isEqualTo("Photo saved.");
        String url = r.data().get("profileImage").asString();
        assertThat(url).startsWith("http://test.local:8080/media/profile/").endsWith(".jpg");
        // A photo replaces the buddy
        assertThat(r.data().get("avatar").isNull()).isTrue();

        MockHttpServletResponse file = fetch(url);
        assertThat(file.getStatus()).isEqualTo(200);
        BufferedImage saved = ImageIO.read(new ByteArrayInputStream(file.getContentAsByteArray()));
        assertThat(saved.getWidth()).isEqualTo(512);
        assertThat(saved.getHeight()).isEqualTo(512);
        assertThat(file.getContentAsByteArray()[0] & 0xFF).isEqualTo(0xFF);
    }

    @Test
    void cameraDataIsRemoved() throws Exception {
        byte[] plain = image("jpg", 300, 300, false);
        // An EXIF block (where phones keep location) right after the JPEG start marker
        byte[] exif = "Exif\0\0GPS-LOCATION-HERE".getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream withExif = new ByteArrayOutputStream();
        withExif.write(plain, 0, 2);
        withExif.write(new byte[]{(byte) 0xFF, (byte) 0xE1, 0, (byte) (exif.length + 2)});
        withExif.write(exif);
        withExif.write(plain, 2, plain.length - 2);

        String token = newPassenger();
        Reply r = upload(token, withExif.toByteArray(), "camera.jpg");
        assertThat(r.status()).isEqualTo(200);
        String saved = new String(fetch(r.data().get("profileImage").asString()).getContentAsByteArray(), StandardCharsets.ISO_8859_1);
        assertThat(saved).doesNotContain("Exif").doesNotContain("GPS-LOCATION");
    }

    /** A camera photo: landscape pixels with EXIF orientation 6 (turn 90° clockwise to view). */
    @Test
    void cameraPhotosAreTurnedUpright() throws Exception {
        // Stored 300 × 100: left half orange, right half dark. Shown upright it's 100 × 300: orange on top
        byte[] plain = image("jpg", 300, 100, false);
        ByteArrayOutputStream tagged = new ByteArrayOutputStream();
        tagged.write(plain, 0, 2);
        byte[] tiff = {'I', 'I', 42, 0, 8, 0, 0, 0, 1, 0, 0x12, 0x01, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0, 0, 0, 0, 0};
        byte[] exif = new byte[6 + tiff.length];
        System.arraycopy("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1), 0, exif, 0, 6);
        System.arraycopy(tiff, 0, exif, 6, tiff.length);
        tagged.write(new byte[]{(byte) 0xFF, (byte) 0xE1, 0, (byte) (exif.length + 2)});
        tagged.write(exif);
        tagged.write(plain, 2, plain.length - 2);

        String token = newPassenger();
        Reply r = upload(token, tagged.toByteArray(), "camera.jpg");
        BufferedImage saved = ImageIO.read(new ByteArrayInputStream(fetch(r.data().get("profileImage").asString()).getContentAsByteArray()));
        Color top = new Color(saved.getRGB(256, 40));
        Color bottom = new Color(saved.getRGB(256, 470));
        assertThat(top.getRed()).as("top is orange").isGreaterThan(200);
        assertThat(bottom.getRed()).as("bottom is dark").isLessThan(60);
    }

    @Test
    void onlyPhotosUnderTheLimit() throws Exception {
        String token = newPassenger();
        Reply text = upload(token, "hello, not a photo".getBytes(), "photo.jpg");
        assertThat(text.status()).isEqualTo(400);
        assertThat(text.message()).isEqualTo("Choose a JPEG or PNG photo.");

        Reply gif = upload(token, image("gif", 50, 50, false), "anim.gif");
        assertThat(gif.message()).isEqualTo("Choose a JPEG or PNG photo.");

        // A JPEG start followed by junk: looks like a photo but isn't one
        Reply broken = upload(token, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3, 4, 5}, "broken.jpg");
        assertThat(broken.message()).isEqualTo("Choose a JPEG or PNG photo.");

        byte[] big = new byte[10 * 1024 * 1024 + 10];
        big[0] = (byte) 0xFF;
        big[1] = (byte) 0xD8;
        big[2] = (byte) 0xFF;
        Reply tooBig = upload(token, big, "huge.jpg");
        assertThat(tooBig.status()).isEqualTo(413);
        assertThat(tooBig.message()).isEqualTo("This photo is too large. Choose one under 10 MB.");
    }

    @Test
    void aNewPhotoOrABuddyReplacesTheOldPhoto() throws Exception {
        String token = newPassenger();
        String first = upload(token, image("jpg", 600, 600, false), "a.jpg").data().get("profileImage").asString();
        String second = upload(token, image("jpg", 600, 600, false), "b.jpg").data().get("profileImage").asString();
        assertThat(second).isNotEqualTo(first);
        assertThat(fetch(first).getStatus()).isEqualTo(404);
        assertThat(fetch(second).getStatus()).isEqualTo(200);

        Reply buddy = update(token, "{\"avatar\": \"panda\"}");
        assertThat(buddy.data().get("profileImage").isNull()).isTrue();
        assertThat(fetch(second).getStatus()).isEqualTo(404);
    }

    @Test
    void removingThePhotoLeavesOtherPeoplesAlone() throws Exception {
        String mine = newPassenger();
        String theirs = newPassenger();
        String myPhoto = upload(mine, image("jpg", 400, 400, false), "me.jpg").data().get("profileImage").asString();
        String theirPhoto = upload(theirs, image("jpg", 400, 400, false), "them.jpg").data().get("profileImage").asString();

        Reply removed = call(delete("/users/me/photo").header("Authorization", "Bearer " + mine));
        assertThat(removed.status()).isEqualTo(200);
        assertThat(removed.message()).isEqualTo("Photo removed.");
        assertThat(removed.data().get("profileImage").isNull()).isTrue();
        assertThat(fetch(myPhoto).getStatus()).isEqualTo(404);
        assertThat(fetch(theirPhoto).getStatus()).isEqualTo(200);
    }

    @Test
    void needsAToken() throws Exception {
        assertThat(call(put("/users/me").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}")).status()).isEqualTo(401);
        assertThat(call(multipart("/users/me/photo").file(new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[]{1}))).status())
                .isEqualTo(401);
        assertThat(call(delete("/users/me/photo")).status()).isEqualTo(401);
    }
}
