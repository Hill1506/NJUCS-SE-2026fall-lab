package cn.edu.nju.hotel.hotel.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RoomTypeRequest(
    @NotBlank @Size(max = 80) String name,
    @Min(1) int capacity,
    @Min(0) @Max(100) int penaltyPercent) {}
