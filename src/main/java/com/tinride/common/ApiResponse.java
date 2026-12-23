package com.tinride.common;

/**
 * Every reply is {status, message, data}, the envelope the phone and admin apps read (NetworkResponse in the app).
 * [message] is shown to the person as it is, so it says what happened and what to do next.
 */
public record ApiResponse<T>(int status, String message, T data) {

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(200, message, data);
    }

    public static ApiResponse<Void> error(int status, String message) {
        return new ApiResponse<>(status, message, null);
    }
}
