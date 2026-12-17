package com.ashutosh.auth_service.authentication.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class LoginUserDto {

    @NotBlank(message = "Email is required")
    @Email(message = "Invalid email format")
    @Size(max = 255, message = "Email must be 255 characters or less")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(max = 72, message = "Password must be 72 characters or less")
    private String password;

    @NotBlank(message = "Registration token is required")
    private String registrationToken;
}
