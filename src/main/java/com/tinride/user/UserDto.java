package com.tinride.user;

/** The user as the apps read it (docs/api/users.md in the app repo); role is lowercase. */
public record UserDto(
        String id,
        String name,
        String email,
        String phoneNumber,
        String profileImage,
        String state,
        String localGovernment,
        String avatar,
        Double rating,
        Integer trips,
        String role) {

    /** [photoUrl]: the link to the uploaded photo (PhotoStorage.url), or null. */
    public static UserDto of(User user, String photoUrl) {
        // Trips come with a later change; the rating is the average once they have 3
        return new UserDto(user.getId().toString(), user.getName(), user.getEmail(), user.getPhoneNumber(), photoUrl,
                user.getState(), user.getLocalGovernment(), user.getAvatar(), user.shownRating(), null, user.getRole().apiName());
    }
}
