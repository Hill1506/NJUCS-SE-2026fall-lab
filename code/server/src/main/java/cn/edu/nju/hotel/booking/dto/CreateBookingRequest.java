package cn.edu.nju.hotel.booking.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public record CreateBookingRequest(
    @NotNull Long roomTypeId,
    @NotNull LocalDate checkIn,
    @NotNull LocalDate checkOut,
    @Min(1) @Max(3) int rooms,
    @Min(1) int guests,
    @NotBlank @Size(max = 60) String contactName,
    @NotBlank @Size(max = 20) String phone,
    @NotBlank @Size(max = 300) String guestNames,
    @JsonProperty("confirmSimilar") Boolean confirmSimilar,
    @NotNull @jakarta.validation.constraints.DecimalMin("0.00") java.math.BigDecimal confirmedAmount) {}
