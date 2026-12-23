package com.tinride.auth;

import com.tinride.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One login on one device. Access tokens carry its id (the "sid" claim), so ending the session stops its tokens at
 * once, not only when they expire.
 */
@Entity
@Table(name = "auth_sessions")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuthSession {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(optional = false)
    private User user;

    /** The app's install id: tells "same phone, new login" from "another phone". */
    private String deviceId;

    @Column(nullable = false, unique = true, length = 64)
    private String refreshTokenHash;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private SessionEndReason endReason;

    public AuthSession(User user, String deviceId, String refreshTokenHash, Instant createdAt, Instant expiresAt) {
        this.user = user;
        this.deviceId = deviceId;
        this.refreshTokenHash = refreshTokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public boolean isActive(Instant now) {
        return endedAt == null && expiresAt.isAfter(now);
    }

    public void end(SessionEndReason reason, Instant now) {
        this.endReason = reason;
        this.endedAt = now;
    }
}
