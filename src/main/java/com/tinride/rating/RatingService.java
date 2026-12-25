package com.tinride.rating;

import com.tinride.common.ApiException;
import com.tinride.ride.Ride;
import com.tinride.ride.RideRepository;
import com.tinride.ride.RideStatus;
import com.tinride.user.User;
import com.tinride.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ratings after a trip, both ways: one per side, within 24 hours of the end, never changed. Each person's average
 * (the last 100 ratings) and count are kept on the user, and shown once they have [MIN_TO_SHOW]. For now ratings are
 * only collected: nothing happens automatically on a low one; HQ reads them in admin.
 */
@Service
public class RatingService {

    public static final Duration WINDOW = Duration.ofHours(24);
    public static final int AVERAGE_OF = 100;
    public static final int MIN_TO_SHOW = 3;

    private final RideRatingRepository ratings;
    private final RideRepository rides;
    private final UserRepository users;
    private final Clock clock;

    public RatingService(RideRatingRepository ratings, RideRepository rides, UserRepository users, Clock clock) {
        this.ratings = ratings;
        this.rides = rides;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public RatingDtos.MyRating rateAsPassenger(UUID passengerId, UUID rideId, RatingDtos.RateBody body) {
        Ride r = rides.findById(rideId).filter(x -> x.getPassenger().getId().equals(passengerId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "We couldn't find this trip."));
        return rate(r, RatingSide.BY_PASSENGER, passengerId, r.getDriver(), body);
    }

    @Transactional
    public RatingDtos.MyRating rateAsDriver(UUID driverId, UUID rideId, RatingDtos.RateBody body) {
        Ride r = rides.findById(rideId).filter(x -> x.getDriver() != null && x.getDriver().getId().equals(driverId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "We couldn't find this trip."));
        return rate(r, RatingSide.BY_DRIVER, driverId, r.getPassenger(), body);
    }

    private RatingDtos.MyRating rate(Ride r, RatingSide side, UUID raterId, User rated, RatingDtos.RateBody body) {
        if (r.getStatus() != RideStatus.COMPLETED || rated == null) {
            throw new ApiException(HttpStatus.CONFLICT, "You can rate a trip once it's completed.");
        }
        if (!withinWindow(r)) throw new ApiException(HttpStatus.CONFLICT, "Trips can be rated for 24 hours after they end.");
        if (ratings.existsByRideIdAndSide(r.getId(), side)) throw new ApiException(HttpStatus.CONFLICT, "You've already rated this trip.");

        Integer stars = body == null ? null : body.stars();
        if (stars == null || stars < 1 || stars > 5) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose 1 to 5 stars.");
        Set<String> tags = new LinkedHashSet<>();
        if (body.tags() != null) {
            for (String t : body.tags()) {
                String tag = side.tags().stream().filter(allowed -> allowed.equalsIgnoreCase(t == null ? "" : t.trim())).findFirst()
                        .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "Choose from: " + String.join(", ", side.tags()) + "."));
                tags.add(tag);
            }
        }
        String note = body.note() == null || body.note().isBlank() ? null : body.note().trim();
        if (note != null && note.length() > 300) throw new ApiException(HttpStatus.BAD_REQUEST, "Keep the note under 300 characters.");

        try {
            ratings.saveAndFlush(new RideRating(r.getId(), side, raterId, rated.getId(), stars, tags.isEmpty() ? null : String.join(",", tags),
                    note, clock.instant()));
        } catch (DataIntegrityViolationException e) {
            // Two taps at once: the first one counts
            throw new ApiException(HttpStatus.CONFLICT, "You've already rated this trip.");
        }
        updateAverage(rated);
        return new RatingDtos.MyRating(stars, List.copyOf(tags));
    }

    private void updateAverage(User rated) {
        List<RideRating> last = ratings.findByRatedIdOrderByAtDesc(rated.getId(), PageRequest.of(0, AVERAGE_OF));
        rated.setRatingAverage(last.stream().mapToInt(RideRating::getStars).average().orElse(0));
        rated.setRatingCount((int) ratings.countByRatedId(rated.getId()));
        users.save(rated);
    }

    /** What [side] gave this ride, or null. */
    @Transactional(readOnly = true)
    public RatingDtos.MyRating mine(UUID rideId, RatingSide side) {
        return ratings.findByRideIdAndSide(rideId, side).map(x -> new RatingDtos.MyRating(x.getStars(), x.tagList())).orElse(null);
    }

    /** Completed, within 24 hours, and not yet rated by [side]. */
    @Transactional(readOnly = true)
    public boolean canRate(Ride r, RatingSide side) {
        return r.getStatus() == RideStatus.COMPLETED && withinWindow(r) && !ratings.existsByRideIdAndSide(r.getId(), side);
    }

    private boolean withinWindow(Ride r) {
        Instant end = r.getCompletedAt();
        return end != null && end.plus(WINDOW).isAfter(clock.instant());
    }

    /** For HQ: the last [count] ratings of [userId], newest first. */
    @Transactional(readOnly = true)
    public List<RatingDtos.AdminRating> recent(UUID userId, int count) {
        return ratings.findByRatedIdOrderByAtDesc(userId, PageRequest.of(0, count)).stream().map(x -> {
            String title = rides.findById(x.getRideId()).map(rr -> rr.getPickup().getName() + " → " + rr.getDropoff().getName()).orElse("");
            return new RatingDtos.AdminRating(x.getRideId().toString(), title, x.getStars(), x.tagList(), x.getNote(), x.getAt().toString());
        }).toList();
    }
}
