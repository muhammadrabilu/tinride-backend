package com.tinride.auth;

import com.tinride.common.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponses.CodeSent> login(@Valid @RequestBody AuthRequests.Login request) {
        return sent(request.channel(), auth.login(request));
    }

    @PostMapping("/register")
    public ApiResponse<AuthResponses.CodeSent> register(@Valid @RequestBody AuthRequests.Register request) {
        return sent(request.channel(), auth.register(request));
    }

    @PostMapping("/validate-otp")
    public ApiResponse<AuthResponses.Tokens> verify(@Valid @RequestBody AuthRequests.VerifyCode request) {
        return ApiResponse.ok("You're logged in.", auth.verify(request));
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthResponses.Tokens> refresh(@Valid @RequestBody AuthRequests.Refresh request) {
        return ApiResponse.ok("Session renewed.", auth.refresh(request));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(@AuthenticationPrincipal Jwt jwt) {
        auth.logout(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString(TokenService.DEVICE_CLAIM));
        return ApiResponse.ok("You're logged out.", null);
    }

    private static ApiResponse<AuthResponses.CodeSent> sent(String asked, OtpService.Sent sent) {
        String message = sent.sentBy() == OtpChannel.from(asked)
                ? "We sent your code by " + sent.sentBy().label() + "."
                : "WhatsApp didn't work for this number, so we sent your code by " + sent.sentBy().label() + " instead.";
        return ApiResponse.ok(message, new AuthResponses.CodeSent(sent.waitMillis(), sent.sentBy().name()));
    }
}
