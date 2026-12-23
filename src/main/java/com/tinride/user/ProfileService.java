package com.tinride.user;

import com.tinride.common.ApiException;
import com.tinride.photo.PhotoProcessor;
import com.tinride.photo.PhotoStorage;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Editing your own profile (design 29): details, the buddy, and an uploaded photo. A photo and a buddy are one
 * choice: picking a buddy removes the photo, uploading a photo clears the buddy.
 */
@Service
public class ProfileService {

    static final Set<String> BUDDIES = Set.of("bear", "rabbit", "fox", "panda", "cat");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private final UserRepository users;
    private final PhotoStorage photos;
    private final PhotoProcessor processor;

    public ProfileService(UserRepository users, PhotoStorage photos, PhotoProcessor processor) {
        this.users = users;
        this.photos = photos;
        this.processor = processor;
    }

    @Transactional(readOnly = true)
    public UserDto get(UUID userId) {
        return dto(find(userId));
    }

    /** Changes only the fields present in [body]; avatar and email may be sent as null to clear them. */
    @Transactional
    public UserDto update(UUID userId, JsonNode body) {
        if (body == null || !body.isObject()) throw new ApiException(HttpStatus.BAD_REQUEST, "Nothing to save.");
        User user = find(userId);
        String oldPhoto = null;

        if (body.has("name")) {
            String name = text(body, "name");
            if (name == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Enter your name.");
            if (name.length() > 60) throw new ApiException(HttpStatus.BAD_REQUEST, "Your name is too long. Use up to 60 letters.");
            user.setName(name);
        }
        if (body.has("avatar")) {
            String avatar = text(body, "avatar");
            if (avatar != null) {
                avatar = avatar.toLowerCase();
                if (!BUDDIES.contains(avatar)) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose one of the buddies.");
                // A buddy replaces the photo
                oldPhoto = user.getProfileImageKey();
                user.setProfileImageKey(null);
            }
            user.setAvatar(avatar);
        }
        if (body.has("email")) {
            String email = text(body, "email");
            if (email != null && !EMAIL.matcher(email).matches()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Enter an email address like name@example.com.");
            }
            user.setEmail(email == null ? null : email.toLowerCase());
        }
        if (body.has("state")) {
            String state = text(body, "state");
            if (state == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose your state.");
            user.setState(state);
        }
        if (body.has("localGovernment")) {
            String lga = text(body, "localGovernment");
            if (lga == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Enter your local government.");
            user.setLocalGovernment(lga);
        }
        if (body.has("phoneNumber")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Your phone number is your login, so it can't be changed here.");
        }
        UserDto saved = dto(users.saveAndFlush(user));
        photos.delete(oldPhoto);
        return saved;
    }

    /** Replaces the photo (and clears the buddy). */
    @Transactional
    public UserDto uploadPhoto(UUID userId, byte[] upload) {
        byte[] jpeg = processor.toProfileJpeg(upload);
        User user = find(userId);
        String old = user.getProfileImageKey();
        user.setProfileImageKey(photos.save(jpeg));
        user.setAvatar(null);
        UserDto saved = dto(users.saveAndFlush(user));
        photos.delete(old);
        return saved;
    }

    /** Back to the buddy or initials. */
    @Transactional
    public UserDto removePhoto(UUID userId) {
        User user = find(userId);
        String old = user.getProfileImageKey();
        user.setProfileImageKey(null);
        UserDto saved = dto(users.saveAndFlush(user));
        photos.delete(old);
        return saved;
    }

    private User find(UUID userId) {
        return users.findById(userId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "This account no longer exists."));
    }

    private UserDto dto(User user) {
        return UserDto.of(user, photos.url(user.getProfileImageKey()));
    }

    /** The trimmed text of [field], or null when it's null or blank. */
    private static String text(JsonNode body, String field) {
        JsonNode node = body.get(field);
        if (node == null || node.isNull()) return null;
        if (!node.isString()) throw new ApiException(HttpStatus.BAD_REQUEST, "Some details aren't in the right format. Check the form and try again.");
        String value = node.asString().trim();
        return value.isEmpty() ? null : value;
    }
}
