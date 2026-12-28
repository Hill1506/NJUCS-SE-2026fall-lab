package cn.edu.nju.hotel.account.dto;

public record LoginResponse(String accessToken, String tokenType, PublicAccount user) {}
