package com.tinride.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** What driver sign up (design 03) collects beyond the account. A new driver waits for Tin HQ's approval. */
@Entity
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DriverProfile {

    @Id
    private UUID userId;

    @MapsId
    @OneToOne(optional = false)
    private User user;

    private String firstName;

    private String lastName;

    private LocalDate dateOfBirth;

    /** MALE, FEMALE or OTHER */
    @Column(length = 10)
    private String gender;

    @Column(nullable = false)
    private boolean approved;

    public DriverProfile(User user) {
        this.user = user;
    }
}
