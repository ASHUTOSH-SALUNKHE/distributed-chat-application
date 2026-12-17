package com.ashutosh.auth_service.authentication.dto;


import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

@Data
public class ReCaptchaVerifyResponseDto {
    private boolean success;

    // Optional fields (useful if you later switch to v3)
    private Double score;
    private String action;

    @JsonProperty("challenge_ts")
    private String challengeTs;

    private String hostname;

    @JsonProperty("error-codes")
    private List<String> errorCodes;

}
