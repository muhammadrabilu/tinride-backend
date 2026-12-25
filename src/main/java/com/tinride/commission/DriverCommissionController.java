package com.tinride.commission;

import com.tinride.common.ApiException;
import com.tinride.common.ApiResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The driver's Earnings and Commission screens (docs/api/driver.md). Driver accounts only (SecurityConfig). */
@RestController
@RequestMapping("/driver")
public class DriverCommissionController {

    private final CommissionService commission;

    public DriverCommissionController(CommissionService commission) {
        this.commission = commission;
    }

    @GetMapping("/earnings")
    public ApiResponse<CommissionDtos.DriverEarnings> earnings(@AuthenticationPrincipal Jwt jwt,
                                                               @RequestParam(defaultValue = "week") String period) {
        return ApiResponse.ok("Your earnings.", commission.earnings(id(jwt), period));
    }

    @GetMapping("/commission")
    public ApiResponse<CommissionDtos.DriverCommission> commission(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok("Your commission.", commission.commission(id(jwt)));
    }

    /** multipart "file" (JPEG, PNG or PDF, up to 10 MB) and optional "amount": proof of a bank transfer. */
    @PostMapping(path = "/commission/receipt", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<CommissionDtos.DriverCommission> receipt(@AuthenticationPrincipal Jwt jwt, @RequestPart("file") MultipartFile file,
                                                               @RequestParam(value = "amount", required = false) Long amount) throws IOException {
        if (file.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "Choose a photo or PDF of your bank receipt.");
        return ApiResponse.ok("Receipt sent. Tin HQ will check it and you'll get a notification.",
                commission.submitProof(id(jwt), file.getBytes(), amount));
    }

    private static UUID id(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
