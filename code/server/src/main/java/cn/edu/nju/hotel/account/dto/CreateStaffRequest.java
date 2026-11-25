package cn.edu.nju.hotel.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Manager/Admin-only request to onboard a staff account bound to a hotel. */
public record CreateStaffRequest(
    @NotBlank String username,
    @NotBlank String password,
    @NotNull String role,
    @NotNull Long hotelId) {}
