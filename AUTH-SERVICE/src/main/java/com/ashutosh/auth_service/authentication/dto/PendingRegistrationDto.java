package com.ashutosh.auth_service.authentication.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor

public class PendingRegistrationDto implements Serializable {
        private String email;
        private String passwordHash;
        private String name;

}
