package com.tinride.user;

import com.tinride.common.ApiException;
import com.tinride.common.ApiResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;

/** The signed-in user's own profile (docs/api/users.md in the app repo). */
@RestController
@RequestMapping("/users/me")
public class UserController {

    private final ProfileService profiles;

    public UserController(ProfileService profiles) {
        this.profiles = profiles;
    }

    /** The signed-in user; also the simplest check that a token works. */
    @GetMapping
    public ApiResponse<UserDto> me(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok("Your account.", profiles.get(id(jwt)));
    }

    /** Name, buddy, email, state, local government: only the fields sent change. */
    @PutMapping
    public ApiResponse<UserDto> update(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) {
        return ApiResponse.ok("Profile saved.", profiles.update(id(jwt), body));
    }

    /** multipart "file": a JPEG or PNG up to 10 MB (gallery or camera). */
    @PostMapping(path = "/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<UserDto> uploadPhoto(@AuthenticationPrincipal Jwt jwt, @RequestPart("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose a JPEG or PNG photo.");
        return ApiResponse.ok("Photo saved.", profiles.uploadPhoto(id(jwt), file.getBytes()));
    }

    @DeleteMapping("/photo")
    public ApiResponse<UserDto> removePhoto(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok("Photo removed.", profiles.removePhoto(id(jwt)));
    }

    private static UUID id(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
