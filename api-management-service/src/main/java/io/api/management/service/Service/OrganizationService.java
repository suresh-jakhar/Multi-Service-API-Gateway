package io.api.management.service.Service;

import io.api.management.service.Dto.requestDto.OrganizationRequest;
import io.api.management.service.Dto.requestDto.OrganizationStatusRequest;
import io.api.management.service.Dto.requestDto.TenantAdminRequest;
import io.api.management.service.Dto.requestDto.TenantOrganizationRequest;
import io.api.management.service.Dto.responseDto.OrganizationResponse;
import io.api.management.service.Dto.responseDto.TenantAdminResponse;
import io.api.management.service.Entity.ManagementUser;
import io.api.management.service.Entity.Organization;
import io.api.management.service.Entity.OrganizationStatus;
import io.api.management.service.Entity.Role;
import io.api.management.service.Exception.ApiException;
import io.api.management.service.Repository.ManagementUserRepository;
import io.api.management.service.Repository.OrganizationRepository;
import io.api.management.service.Repository.RoleRepository;
import io.api.management.service.audit.AuditContext;
import io.api.management.service.audit.Audited;
import io.api.management.service.event.GatewayConfigurationEventService;
import org.springframework.stereotype.Service;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class OrganizationService {

    private final OrganizationRepository organizationRepository;
    private final ManagementUserRepository managementUserRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final TenantContext tenantContext;
    private final GatewayConfigurationEventService configurationEventService;

    public OrganizationService(OrganizationRepository organizationRepository,
                               ManagementUserRepository managementUserRepository,
                               RoleRepository roleRepository, PasswordEncoder passwordEncoder,
                               TenantContext tenantContext,
                               GatewayConfigurationEventService configurationEventService) {
        this.organizationRepository = organizationRepository;
        this.managementUserRepository = managementUserRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.tenantContext = tenantContext;
        this.configurationEventService = configurationEventService;
    }

    @Audited(action = "CREATE_ORGANIZATION", resourceType = "ORGANIZATION", details = "Organization created")
    @Transactional
    public OrganizationResponse create(OrganizationRequest request) {
        checkUnique(request.getName(), request.getSlug(), null);

        Organization organization = new Organization();
        organization.setName(request.getName());
        organization.setSlug(request.getSlug());
        organization.setStatus(OrganizationStatus.PENDING);
        organization.setCreatedAt(LocalDateTime.now());
        organization.setUpdatedAt(LocalDateTime.now());

        organizationRepository.save(organization);
        AuditContext.set(organization, organization.getId().toString());

        return OrganizationResponse.from(organization);
    }

    @Transactional(readOnly = true)
    public List<OrganizationResponse> findAll() {
        List<OrganizationResponse> response = new ArrayList<OrganizationResponse>();

        for(Organization organization :
                organizationRepository.findAllByStatusNot(OrganizationStatus.DELETED)) {
            response.add(OrganizationResponse.from(organization));
        }
        return response;
    }

    @Transactional(readOnly = true)
    public OrganizationResponse findById(Long id) {
        return OrganizationResponse.from(getOrganization(id));
    }

    @Audited(action = "UPDATE_ORGANIZATION", resourceType = "ORGANIZATION", details = "Organization details updated")
    @Transactional
    public OrganizationResponse update(Long id, OrganizationRequest request) {
        Organization organization = getOrganization(id);
        AuditContext.set(organization, id.toString());

        checkUnique(request.getName(), request.getSlug(), id);

        organization.setName(request.getName());
        organization.setSlug(request.getSlug());
        organization.setUpdatedAt(LocalDateTime.now());

        configurationEventService.publish("ORGANIZATION_UPDATED" , organization.getId(),
                null, null);
        return OrganizationResponse.from(organization);
    }

    @Audited(action = "CHANGE_ORGANIZATION_STATUS", resourceType = "ORGANIZATION")
    @Transactional
    public OrganizationResponse changeStatus(Long id, OrganizationStatusRequest request) {
        Organization organization = getOrganization(id);
        AuditContext.set(organization, id.toString());
        AuditContext.setDetails("Status changed to " + request.getStatus());

        if(request.getStatus() == OrganizationStatus.DELETED) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Use DELETE to soft-delete an organization");
        }

        organization.setStatus(request.getStatus());
        organization.setUpdatedAt(LocalDateTime.now());

        configurationEventService.publish("ORGANIZATION_"+request.getStatus() , organization.getId(),
                null, null);
        return OrganizationResponse.from(organization);
    }

    @Audited(action = "DELETE_ORGANIZATION", resourceType = "ORGANIZATION", details = "Organization soft-deleted")
    @Transactional
    public void delete(Long id) {
        Organization organization = getOrganization(id);
        AuditContext.set(organization, id.toString());
        organization.setStatus(OrganizationStatus.DELETED);
        organization.setDeletedAt(LocalDateTime.now());
        organization.setUpdatedAt(LocalDateTime.now());
        configurationEventService.publish("ORGANIZATION_DELETED" , organization.getId(),
                null, null);
    }

    //tenant admin crud

    @Audited(action = "CREATE_TENANT_ADMIN", resourceType = "TENANT_ADMIN", details = "Tenant administrator created")
    @Transactional
    public TenantAdminResponse createTenantAdmin(Long organizationId, TenantAdminRequest request) {
        Organization organization = getOrganization(organizationId);
        AuditContext.set(organization, organizationId.toString());

        if(managementUserRepository.findByOrganizationId(organizationId).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This organization already has a tenant administrator");
        }

        if(managementUserRepository.existsByUsername(request.getUsername())) {
            throw new ApiException(HttpStatus.CONFLICT, "Username already exists");
        }

        Role role = roleRepository.findByName("TENANT_ADMIN")
                .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "TENANT_ADMIN role is missing"));

        ManagementUser user = new ManagementUser();
        user.setOrganization(organization);
        user.setRole(role);
        user.setUsername(request.getUsername());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setEnabled(request.isEnabled());
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        managementUserRepository.save(user);
        AuditContext.set(organization, user.getId().toString());

        return TenantAdminResponse.from(user);
    }

    @Transactional(readOnly = true)
    public TenantAdminResponse getTenantAdmin(Long organizationId) {
        return TenantAdminResponse.from(getTenantAdminEntity(organizationId));
    }

    @Audited(action = "UPDATE_TENANT_ADMIN", resourceType = "TENANT_ADMIN", details = "Tenant administrator updated")
    @Transactional
    public TenantAdminResponse updateTenantAdmin(Long organizationId, TenantAdminRequest request) {
        ManagementUser user = getTenantAdminEntity(organizationId);
        AuditContext.set(user.getOrganization(), user.getId().toString());

        if(!user.getUsername().equals(request.getUsername())
                && managementUserRepository.existsByUsername(request.getUsername())) {
            throw new ApiException(HttpStatus.CONFLICT, "Username already exists");
        }

        user.setUsername(request.getUsername());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setEnabled(request.isEnabled());
        user.setUpdatedAt(LocalDateTime.now());

        return TenantAdminResponse.from(user);
    }

    @Audited(action = "DELETE_TENANT_ADMIN", resourceType = "TENANT_ADMIN", details = "Tenant administrator deleted")
    @Transactional
    public void deleteTenantAdmin(Long organizationId) {
        ManagementUser user = getTenantAdminEntity(organizationId);
        AuditContext.set(user.getOrganization(), user.getId().toString());

        managementUserRepository.delete(user);
    }

    private ManagementUser getTenantAdminEntity(Long organizationId) {
        getOrganization(organizationId);
        return managementUserRepository.findByOrganizationId(organizationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Tenant administrator not found"));
    }


    private Organization getOrganization(Long id) {
        return organizationRepository.findByIdAndStatusNot(id, OrganizationStatus.DELETED)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Organization not found"));
    }

    private void checkUnique(String name, String slug, Long currentId) {
        if(organizationRepository.existsByNameIgnoreCase(name)) {
            Organization current = currentId == null ?
                    null : organizationRepository.findById(currentId).orElse(null);

            if(current == null || !current.getName().equalsIgnoreCase(name)) {
                throw new ApiException(HttpStatus.CONFLICT, "Organization name already exists");
            }
        }

        if(organizationRepository.existsBySlugIgnoreCase(slug)) {
            Organization current = currentId == null ?
                    null : organizationRepository.findById(currentId).orElse(null);

            if(current == null || !current.getSlug().equalsIgnoreCase(slug)) {
                throw new ApiException(HttpStatus.CONFLICT, "Organization slug already exists");
            }
        }
    }

    //methods for tenant
    @Audited(action = "UPDATE_OWN_ORGANIZATION", resourceType = "ORGANIZATION", details = "Tenant updated organization name")
    @Transactional
    public OrganizationResponse updateOwnOrganization(TenantOrganizationRequest request) {
        Organization organization = tenantContext.getOrganization();
        AuditContext.set(organization, organization.getId().toString());

        if(!organization.getName().equalsIgnoreCase(request.getName())
                && organizationRepository.existsByNameIgnoreCase(request.getName())) {
            throw new ApiException(HttpStatus.CONFLICT, "Organization name already exists");
        }

        organization.setName(request.getName());
        organization.setUpdatedAt(LocalDateTime.now());

        return OrganizationResponse.from(organization);
    }

    @Transactional(readOnly = true)
    public OrganizationResponse getOwnOrganization() {
        return OrganizationResponse.from(tenantContext.getOrganization());
    }


}
