package com.tinride.common;

import com.tinride.auth.SessionReplacedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Turns every failure into the {status, message, data} envelope, never a stack trace or Spring's default page. */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiResponse<Void>> api(ApiException e) {
        return reply(e.status(), e.getMessage());
    }

    /** The apps sign out with "You logged in on another device" when they see this header. */
    @ExceptionHandler(SessionReplacedException.class)
    ResponseEntity<ApiResponse<Void>> replaced(SessionReplacedException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(SessionReplacedException.HEADER, "1")
                .body(ApiResponse.error(401, e.getMessage()));
    }

    /** Over spring.servlet.multipart.max-file-size: rejected before the photo code sees it. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiResponse<Void>> tooLarge(MaxUploadSizeExceededException e) {
        return reply(HttpStatus.PAYLOAD_TOO_LARGE, "This photo is too large. Choose one under 10 MB.");
    }

    @ExceptionHandler({MissingServletRequestPartException.class, MultipartException.class})
    ResponseEntity<ApiResponse<Void>> noFile(Exception e) {
        return reply(HttpStatus.BAD_REQUEST, "Choose a JPEG or PNG photo.");
    }

    /** Two changes to the same record at once (Ride.version): the later one is refused rather than lost. */
    @ExceptionHandler(org.springframework.orm.ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ApiResponse<Void>> conflict(Exception e) {
        return reply(HttpStatus.CONFLICT, "This was just changed. Check it and try again.");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiResponse<Void>> invalid(MethodArgumentNotValidException e) {
        var field = e.getBindingResult().getFieldError();
        return reply(HttpStatus.BAD_REQUEST, field != null && field.getDefaultMessage() != null
                ? field.getDefaultMessage() : "Some details are missing. Check the form and try again.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiResponse<Void>> unreadable(HttpMessageNotReadableException e) {
        return reply(HttpStatus.BAD_REQUEST, "Some details aren't in the right format. Check the form and try again.");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiResponse<Void>> notFound(NoResourceFoundException e) {
        return reply(HttpStatus.NOT_FOUND, "This page doesn't exist.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiResponse<Void>> method(HttpRequestMethodNotSupportedException e) {
        return reply(HttpStatus.METHOD_NOT_ALLOWED, "This request isn't supported here.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiResponse<Void>> unexpected(Exception e) {
        log.error("Unexpected error", e);
        return reply(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on our side. Please try again.");
    }

    private static ResponseEntity<ApiResponse<Void>> reply(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(ApiResponse.error(status.value(), message));
    }
}
