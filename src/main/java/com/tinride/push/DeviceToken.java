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
 * A phone's Firebase token, so the backend can push to it. Tied to the phone (the app's install ID): pushes only go
 * to the account's current phone (User.activeDeviceId), so after a login elsewhere the old phone gets nothing more.
 * (Table push_tokens: the older device_tokens table was tied to sessions and is no longer used.)
 */
@Entity
@Table(name = "push_tokens")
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

    /** The app's install ID, as in the tokens' "dev" claim. */
    @Column(nullable = false)
    private String deviceId;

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
