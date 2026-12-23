package com.tinride.photo;

/**
 * Where profile photos live. A folder on disk for now; S3 or similar can replace it without changing the apps,
 * which only see the URL.
 */
public interface PhotoStorage {

    /** Stores a ready JPEG under a new random name; returns that name (the key). */
    String save(byte[] jpeg);

    /** Deletes the photo; a missing one is fine. */
    void delete(String key);

    /** The link the apps load the photo from, or null for no photo. */
    String url(String key);
}
