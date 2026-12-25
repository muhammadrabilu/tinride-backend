package com.tinride.rating;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RideRatingRepository extends JpaRepository<RideRating, UUID> {

    Optional<RideRating> findByRideIdAndSide(UUID rideId, RatingSide side);

    boolean existsByRideIdAndSide(UUID rideId, RatingSide side);

    /** Newest first: the last 100 make the average; the last 20 show in admin. */
    List<RideRating> findByRatedIdOrderByAtDesc(UUID ratedId, Pageable page);

    long countByRatedId(UUID ratedId);
}
