package com.ashutosh.auth_service.authentication.Mapper;

import com.ashutosh.auth_service.authentication.dto.PendingRegistrationDto;
import com.ashutosh.auth_service.authentication.entity.User;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface UserMapper {

    @Mapping(source = "name", target = "name")
    @Mapping(source = "email", target = "email")
    @Mapping(source = "passwordHash", target = "passwordHash")
    User toUser(PendingRegistrationDto pendingRegistrationDto);
}
