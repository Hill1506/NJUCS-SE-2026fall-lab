package cn.edu.nju.hotel.hotel.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record HotelRequest(
    @NotBlank @Size(max = 120) String name,
    @NotBlank @Size(max = 60) String city,
    @NotBlank @Size(max = 200) String address) {}
