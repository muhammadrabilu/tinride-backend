package com.tinride.auth;

import java.util.UUID;

/** Account events the old phone hears about at once by push (push/Notifier), not only at its next refresh. */
public final class AuthEvents {

    private AuthEvents() {
    }

    /** The account logged in on another phone; [oldDeviceId] is the phone that's now logged out. */
    public record LoggedInElsewhere(UUID userId, String oldDeviceId) {
    }

    /** Tin HQ suspended or rejected the account. */
    /** The account was deleted: these phones (its push tokens, read before they were deleted) log out. */
    public record AccountDeleted(UUID userId, java.util.List<String> pushTokens) {
    }

    public record AccountStopped(UUID userId) {
    }
}
