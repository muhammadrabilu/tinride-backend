package com.tinride.user;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** What park registration (design 11, step 1) collects. The account's name is the owner or manager's. */
@Entity
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ParkProfile {

    @Id
    private UUID userId;

    @MapsId
    @OneToOne(optional = false)
    private User user;

    private String parkName;

    private String city;

    private String address;

    private int vehicles;

    @ElementCollection
    @CollectionTable(name = "park_profile_routes")
    @Column(name = "route")
    private List<String> routes = new ArrayList<>();

    @Column(nullable = false)
    private boolean approved;

    public ParkProfile(User user) {
        this.user = user;
    }
}
