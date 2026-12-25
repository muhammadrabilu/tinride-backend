package com.tinride.user;

import com.tinride.auth.AuthResponses;
import com.tinride.auth.OtpService;
import com.tinride.common.ApiResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Deleting an account: in the app (/users/me/delete), and on the web page /delete-account (/account/delete). */
@RestController
public class AccountDeletionController {

    public record CodeRequest(String channel, String phoneNumber) {
    }

    public record DeleteRequest(String code, String phoneNumber) {
    }

    private final AccountDeletionService deletion;

    public AccountDeletionController(AccountDeletionService deletion) {
        this.deletion = deletion;
    }

    @PostMapping("/users/me/delete/code")
    public ApiResponse<AuthResponses.CodeSent> code(@AuthenticationPrincipal Jwt jwt, @RequestBody(required = false) CodeRequest body) {
        return sent(deletion.sendCode(UUID.fromString(jwt.getSubject()), body == null ? null : body.channel()));
    }

    @PostMapping("/users/me/delete")
    public ApiResponse<Void> delete(@AuthenticationPrincipal Jwt jwt, @RequestBody DeleteRequest body) {
        deletion.delete(UUID.fromString(jwt.getSubject()), body.code());
        return ApiResponse.ok("Your account was deleted.", null);
    }

    @PostMapping("/account/delete/code")
    public ApiResponse<AuthResponses.CodeSent> codeByPhone(@RequestBody CodeRequest body) {
        return sent(deletion.sendCodeByPhone(body.phoneNumber(), body.channel()));
    }

    @PostMapping("/account/delete")
    public ApiResponse<Void> deleteByPhone(@RequestBody DeleteRequest body) {
        deletion.deleteByPhone(body.phoneNumber(), body.code());
        return ApiResponse.ok("Your account was deleted.", null);
    }

    /** The page Google Play links to, for people without the app. */
    @GetMapping(value = "/delete-account", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> page() throws IOException {
        String html = new ClassPathResource("pages/delete-account.html").getContentAsString(StandardCharsets.UTF_8);
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8)).body(html);
    }

    private static ApiResponse<AuthResponses.CodeSent> sent(OtpService.Sent sent) {
        return ApiResponse.ok("We sent your code by " + sent.sentBy().label() + ".",
                new AuthResponses.CodeSent(sent.waitMillis(), sent.sentBy().name()));
    }
}
