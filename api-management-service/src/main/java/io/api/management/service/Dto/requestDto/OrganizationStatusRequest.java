package io.api.management.service.Dto.requestDto;

import io.api.management.service.Entity.OrganizationStatus;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;

@Getter
@Setter
public class OrganizationStatusRequest {
    @NonNull
    private OrganizationStatus status;
}
