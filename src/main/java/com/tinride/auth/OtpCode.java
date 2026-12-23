package com.tinride.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A login code sent to a number. Kept after use: the hourly limit counts the codes sent. */
@Entity
@Table(name = "otp_codes", indexes = @Index(columnList = "phoneNumber, createdAt"))
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OtpCode {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false, length = 20)
    private String phoneNumber;

    @Column(nullable = false, length = 64)
    private String codeHash;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant expiresAt;

    private int attemptsLeft;

    /** Set when the code is entered correctly, or a newer code replaces it. */
    private Instant usedAt;

    public OtpCode(String phoneNumber, String codeHash, Instant createdAt, Instant expiresAt, int attemptsLeft) {
        this.phoneNumber = phoneNumber;
        this.codeHash = codeHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.attemptsLeft = attemptsLeft;
    }
}
