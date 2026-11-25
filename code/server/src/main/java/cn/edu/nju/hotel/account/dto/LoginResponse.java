package cn.edu.nju.hotel.account.dto;

import java.time.Instant;

public record LoginResponse(String token, Instant expiresAt, AccountView account) {}
