package com.example.audit_service.mapper;

import com.example.audit_service.dto.AuditEventResponse;
import com.example.audit_service.model.AuditEvent;
import org.mapstruct.Mapper;
import org.mapstruct.MappingConstants;

import java.util.List;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface AuditMapper {

    AuditEventResponse toResponse(AuditEvent event);

    List<AuditEventResponse> toResponseList(List<AuditEvent> events);
}
