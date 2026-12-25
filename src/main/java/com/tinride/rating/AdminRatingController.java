package com.tinride.rating;

import com.tinride.common.ApiResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HQ reads how a driver is rated: the last 20, with tags and notes. Nothing happens automatically on a low one. */
@RestController
@RequestMapping("/admin")
public class AdminRatingController {

    private final RatingService ratings;

    public AdminRatingController(RatingService ratings) {
        this.ratings = ratings;
    }

    @GetMapping("/drivers/{id}/ratings")
    public ApiResponse<List<RatingDtos.AdminRating>> driver(@PathVariable UUID id) {
        return ApiResponse.ok("Ratings.", ratings.recent(id, 20));
    }
}
