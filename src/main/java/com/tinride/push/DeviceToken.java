package com.tinride.push;

import com.tinride.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * A phone's Firebase token, so the backend can push to it. Tied to the login session: when the session ends (logout,
 * a login on another phone, suspension) the token isn't used any more.
 */
@Entity
@Table(name = "device_tokens")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DeviceToken {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false, unique = true, length = 512)
    private String token;

    @ManyToOne(optional = false)
    private User user;

    @Column(nullable = false)
    private UUID sessionId;

    /** android or ios */
    @Column(length = 10)
    private String platform;

    /** The Profile switch "Ride notifications": off, the passenger gets no trip updates. */
    private boolean rideUpdates;

    private Instant createdAt;

    private Instant updatedAt;

    public DeviceToken(String token, User user) {
        this.token = token;
        this.user = user;
    }
}
