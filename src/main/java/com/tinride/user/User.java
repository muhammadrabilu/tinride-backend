package com.tinride.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** An account. The phone number is the login: there are no passwords, only codes sent to the number. */
@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

    @Id
    @GeneratedValue
    private UUID id;

    /** +2348031234567 */
    @Column(nullable = false, unique = true, length = 20)
    private String phoneNumber;

    private String name;

    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserRole role;

    private String state;

    private String localGovernment;

    /** The buddy chosen on Profile (bear, rabbit, fox, panda, cat); null shows initials. */
    private String avatar;

    /** The uploaded photo's storage key (PhotoStorage); shown instead of the buddy. Null for none. */
    private String profileImageKey;

    /**
     * False until the first code is entered. Sign up creates the account before that, so an unverified one can be
     * signed up again (someone typed the wrong number, or gave up) instead of blocking the number.
     */
    @Column(nullable = false)
    private boolean verified;

    /**
     * Stateless tokens carry this; refresh refuses tokens with an older one. Bumped by a login on another phone,
     * logout, and Tin HQ suspending or rejecting the account.
     */
    @ColumnDefault("0")
    private int tokenVersion;

    /** The phone that logged in last (the app's install ID): one phone per account, and the one pushes go to. */
    private String activeDeviceId;

    /** The average of their last 100 trip ratings, and how many they have in all (RatingService). */
    private Double ratingAverage;

    @Column(nullable = false)
    @ColumnDefault("0")
    private int ratingCount;

    /** Set when the person deleted their account: their name, number, email and photo are gone (AccountDeletionService). */
    private Instant deletedAt;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    public User(String phoneNumber, UserRole role) {
        this.phoneNumber = phoneNumber;
        this.role = role;
    }

    /** The rating to show (4.9), or null until they have 3 ratings: a single 1★ shouldn't define anyone. */
    public Double shownRating() {
        if (ratingAverage == null || ratingCount < com.tinride.rating.RatingService.MIN_TO_SHOW) return null;
        return Math.round(ratingAverage * 10) / 10.0;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    /** The name to show others: "Deleted user" once the account is deleted. */
    public String shownName() {
        return deletedAt != null ? "Deleted user" : name;
    }

    /** The number to show HQ; none once deleted. */
    public String shownPhone() {
        return deletedAt != null ? null : phoneNumber;
    }
}
