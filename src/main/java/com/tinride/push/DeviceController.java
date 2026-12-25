package com.tinride.push;

import com.tinride.auth.TokenService;
import com.tinride.common.ApiException;
import com.tinride.common.ApiResponse;
import com.tinride.user.UserRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The phone's push token (docs/api/notifications.md in the app repo). Sent after login and on every app start. */
@RestController
@RequestMapping("/devices")
public class DeviceController {

    private final DeviceTokenRepository tokens;
    private final UserRepository users;
    private final Clock clock;

    public DeviceController(DeviceTokenRepository tokens, UserRepository users, Clock clock) {
        this.tokens = tokens;
        this.users = users;
        this.clock = clock;
    }

    /** [rideUpdates]: the Profile switch "Ride notifications" (trip updates for passengers); true when left out. */
    public record Register(String token, String platform, Boolean rideUpdates) {
    }

    @PostMapping
    @Transactional
    public ApiResponse<Void> register(@AuthenticationPrincipal Jwt jwt, @RequestBody Register body) {
        if (body == null || body.token() == null || body.token().isBlank() || body.token().length() > 512) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "This phone couldn't be set up for notifications.");
        }
        UUID userId = UUID.fromString(jwt.getSubject());
        // The same phone may have been someone else's (logged out, another account): it's now this user's
        DeviceToken t = tokens.findByToken(body.token().trim()).orElse(null);
        if (t == null) {
            t = new DeviceToken(body.token().trim(), users.getReferenceById(userId));
            t.setCreatedAt(clock.instant());
        } else {
            t.setUser(users.getReferenceById(userId));
        }
        t.setSessionId(UUID.fromString(jwt.getClaimAsString(TokenService.SESSION_CLAIM)));
        t.setPlatform(body.platform() == null ? null : body.platform().trim().toLowerCase());
        t.setRideUpdates(!Boolean.FALSE.equals(body.rideUpdates()));
        t.setUpdatedAt(clock.instant());
        tokens.save(t);
        return ApiResponse.ok("Notifications on.", null);
    }

    /** At logout: this phone stops getting this account's notifications. */
    @DeleteMapping("/{token}")
    @Transactional
    public ApiResponse<Void> unregister(@AuthenticationPrincipal Jwt jwt, @PathVariable String token) {
        tokens.findByToken(token).filter(t -> t.getUser().getId().toString().equals(jwt.getSubject())).ifPresent(tokens::delete);
        return ApiResponse.ok("Notifications off on this phone.", null);
    }
}
