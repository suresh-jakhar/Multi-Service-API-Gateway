package io.api.management.service.config;

import io.api.management.service.Entity.ManagementUser;
import io.api.management.service.Entity.Role;
import io.api.management.service.Repository.ManagementUserRepository;
import io.api.management.service.Repository.RoleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Component
public class AccountBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AccountBootstrapRunner.class);

    private final ManagementUserRepository managementUserRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final String platformAdminUsername;
    private final String platformAdminPassword;
    private final String gatewayUsername;
    private final String gatewayPassword;

    public AccountBootstrapRunner(
            ManagementUserRepository managementUserRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            @Value("${bootstrap.platform-admin.username:${GATEKEEPER_PLATFORM_ADMIN_USERNAME:platform-admin}}") String platformAdminUsername,
            @Value("${bootstrap.platform-admin.password:${GATEKEEPER_PLATFORM_ADMIN_PASSWORD:platform123}}") String platformAdminPassword,
            @Value("${bootstrap.gateway-service.username:${GATEKEEPER_GATEWAY_USERNAME:gateway-service}}") String gatewayUsername,
            @Value("${bootstrap.gateway-service.password:${GATEKEEPER_GATEWAY_PASSWORD:gateway123}}") String gatewayPassword) {
        this.managementUserRepository = managementUserRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.platformAdminUsername = platformAdminUsername;
        this.platformAdminPassword = platformAdminPassword;
        this.gatewayUsername = gatewayUsername;
        this.gatewayPassword = gatewayPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        syncAccount(platformAdminUsername, platformAdminPassword, "PLATFORM_ADMIN");
        syncAccount(gatewayUsername, gatewayPassword, "GATEWAY_SERVICE");
    }

    private void syncAccount(String username, String rawPassword, String roleName) {
        if(username == null || username.trim().isEmpty() ||
                rawPassword == null || rawPassword.isEmpty()) {
            log.warn("Skipping bootstrap for role {} due to missing credentials", roleName);
            return;
        }

        String trimmedUsername = username.trim();
        Optional<ManagementUser> existing = managementUserRepository.findByUsername(trimmedUsername);

        if(existing.isPresent()) {
            ManagementUser user = existing.get();
            if(!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
                user.setPasswordHash(passwordEncoder.encode(rawPassword));
                user.setUpdatedAt(LocalDateTime.now());
                log.info("Updated password hash for bootstrap account {}", trimmedUsername);
            }
            return;
        }

        Role role = roleRepository.findByName(roleName)
                .orElseThrow(() -> new IllegalStateException("Required role missing: " + roleName));

        ManagementUser user = new ManagementUser();
        user.setOrganization(null);
        user.setRole(role);
        user.setUsername(trimmedUsername);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setEnabled(true);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        managementUserRepository.save(user);
        log.info("Created bootstrap account {} with role {}", trimmedUsername, roleName);
    }
}
