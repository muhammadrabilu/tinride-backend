package com.tinride.commission;

import com.tinride.admin.AdminDtos;
import com.tinride.common.ApiResponse;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tin HQ's commission work: payments to check, cash at the office, reversals, flags (docs/api/admin.md). */
@RestController
@RequestMapping("/admin")
public class AdminCommissionController {

    private final CommissionService commission;

    public AdminCommissionController(CommissionService commission) {
        this.commission = commission;
    }

    @GetMapping("/payments")
    public ApiResponse<AdminDtos.Page<CommissionDtos.AdminPayment>> payments(@RequestParam(defaultValue = "pending") String status,
                                                                            @RequestParam(defaultValue = "0") int page,
                                                                            @RequestParam(defaultValue = "50") int size) {
        return ApiResponse.ok("Payments.", commission.list(status, page, size));
    }

    /** Body {amount}: what Tin HQ received; left out, the amount the driver entered. */
    @PostMapping("/payments/{id}/approve")
    public ApiResponse<CommissionDtos.AdminPayment> approve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                                            @RequestBody(required = false) CommissionDtos.AmountBody body) {
        return ApiResponse.ok("Payment approved. The receipt is ready and the driver was told.",
                commission.approve(id, body == null ? null : body.amount(), admin(jwt)));
    }

    @PostMapping("/payments/{id}/reject")
    public ApiResponse<CommissionDtos.AdminPayment> reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                                           @RequestBody AdminDtos.ReasonBody body) {
        return ApiResponse.ok("Payment rejected. The driver will see your reason.", commission.reject(id, body == null ? null : body.reason(), admin(jwt)));
    }

    @PostMapping("/payments/{id}/reverse")
    public ApiResponse<CommissionDtos.AdminPayment> reverse(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                                            @RequestBody AdminDtos.ReasonBody body) {
        return ApiResponse.ok("Payment reversed. A reversal receipt was issued.", commission.reverse(id, body == null ? null : body.reason(), admin(jwt)));
    }

    @GetMapping("/drivers/{id}/commission")
    public ApiResponse<CommissionDtos.AdminDriverCommission> driver(@PathVariable UUID id) {
        return ApiResponse.ok("Commission.", commission.forAdmin(id));
    }

    /** Cash paid at the office: {amount, note}. */
    @PostMapping("/drivers/{id}/payments")
    public ApiResponse<CommissionDtos.AdminPayment> cash(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                                         @RequestBody CommissionDtos.AmountBody body) {
        return ApiResponse.ok("Payment recorded and receipted.",
                commission.recordCash(id, body == null ? null : body.amount(), body == null ? null : body.note(), admin(jwt)));
    }

    @PostMapping("/drivers/{id}/flag")
    public ApiResponse<CommissionDtos.AdminDriverCommission> flag(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                                                  @RequestBody AdminDtos.ReasonBody body) {
        commission.flagByHand(id, body == null ? null : body.reason(), admin(jwt));
        return ApiResponse.ok("Driver flagged. They can't go online until you clear it.", commission.forAdmin(id));
    }

    @PostMapping("/drivers/{id}/unflag")
    public ApiResponse<CommissionDtos.AdminDriverCommission> unflag(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                                                    @RequestBody AdminDtos.ReasonBody body) {
        commission.unflagByHand(id, body == null ? null : body.reason(), admin(jwt));
        return ApiResponse.ok("Flag cleared. They can go online again.", commission.forAdmin(id));
    }

    private static UUID admin(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
