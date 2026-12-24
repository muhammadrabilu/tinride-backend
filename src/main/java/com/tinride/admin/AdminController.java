package com.tinride.admin;

import com.tinride.common.ApiResponse;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tin HQ (docs/api/admin.md in the app repo). Admin accounts only (SecurityConfig). */
@RestController
@RequestMapping("/admin")
public class AdminController {

    private final AdminService admin;

    public AdminController(AdminService admin) {
        this.admin = admin;
    }

    /** The fare settings (per km, per minute, minimum, factors, fees, commission) and example fares. */
    @GetMapping("/fares")
    public ApiResponse<AdminDtos.Fares> fares() {
        return ApiResponse.ok("Fare settings.", admin.fares());
    }

    /** New fare settings, for new quotes from now on (rides already booked keep their price). */
    @PutMapping("/fares")
    public ApiResponse<AdminDtos.Fares> updateFares(@AuthenticationPrincipal Jwt jwt, @RequestBody AdminDtos.FaresUpdate body) {
        return ApiResponse.ok("Fares saved. New quotes use them now.", admin.updateFares(body, UUID.fromString(jwt.getSubject())));
    }

    @GetMapping("/overview")
    public ApiResponse<Map<String, Long>> overview() {
        return ApiResponse.ok("Overview.", admin.overview());
    }

    @GetMapping("/drivers")
    public ApiResponse<AdminDtos.Page<AdminDtos.AdminDriver>> drivers(@RequestParam(defaultValue = "pending") String status,
                                                                      @RequestParam(defaultValue = "0") int page,
                                                                      @RequestParam(defaultValue = "50") int size) {
        return ApiResponse.ok("Drivers.", admin.drivers(status, page, size));
    }

    @GetMapping("/drivers/{id}")
    public ApiResponse<AdminDtos.AdminDriver> driver(@PathVariable UUID id) {
        return ApiResponse.ok("Driver.", admin.driver(id));
    }

    /** The vehicle checked at the office; any time (before approval, or a change of vehicle later). */
    @PutMapping("/drivers/{id}/vehicle")
    public ApiResponse<AdminDtos.AdminDriver> vehicle(@PathVariable UUID id, @RequestBody AdminDtos.VehicleBody body) {
        return ApiResponse.ok("Vehicle saved.", admin.saveVehicle(id, body));
    }

    /** Body optional when the vehicle is already saved. */
    @PostMapping("/drivers/{id}/approve")
    public ApiResponse<AdminDtos.AdminDriver> approve(@PathVariable UUID id, @RequestBody(required = false) AdminDtos.VehicleBody body) {
        return ApiResponse.ok("Driver approved. They can go online now.", admin.approve(id, body));
    }

    @PostMapping("/drivers/{id}/reject")
    public ApiResponse<AdminDtos.AdminDriver> reject(@PathVariable UUID id, @RequestBody AdminDtos.ReasonBody body) {
        return ApiResponse.ok("Driver rejected. They'll see your reason.", admin.reject(id, body));
    }

    @PostMapping("/drivers/{id}/suspend")
    public ApiResponse<AdminDtos.AdminDriver> suspend(@PathVariable UUID id, @RequestBody AdminDtos.ReasonBody body) {
        return ApiResponse.ok("Driver suspended and logged out.", admin.suspend(id, body));
    }
}
