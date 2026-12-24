package com.tinride.auth;

/** Why a session stopped working. */
public enum SessionEndReason {
    /** The user logged out. */
    LOGGED_OUT,
    /** A new login on another device: the apps tell the user they're now logged in elsewhere. */
    REPLACED,
    /** A new login on the same device: nothing to tell anyone. */
    SUPERSEDED,
    /** Tin HQ suspended or rejected the account. */
    ACCOUNT_STOPPED
}
