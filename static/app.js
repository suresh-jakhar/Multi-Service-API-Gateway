(function() {
    "use strict";

    var SESSION_KEY = "gatekeeper-control-plane-session";
    var CONFIG = window.GATEKEEPER_CONFIG || {};
    var API_BASE_URL = (CONFIG.apiBaseUrl || window.GATEKEEPER_API_BASE_URL || "http://localhost:8081").replace(/\/+$/, "");
    var ANALYTICS_BASE_URL = (CONFIG.analyticsBaseUrl || window.GATEKEEPER_ANALYTICS_BASE_URL || "http://localhost:8082").replace(/\/+$/, "");
    var GATEWAY_BASE_URL = (CONFIG.gatewayBaseUrl || window.GATEKEEPER_GATEWAY_BASE_URL || "http://localhost:8080").replace(/\/+$/, "");
    var state = {
        token: null,
        username: null,
        role: null,
        organizationId: null,
        organizations: [],
        routes: [],
        organization: null,
        audits: [],
        analyticsRange: "all",
        analyticsRouteFilter: "",
        analyticsSummary: null,
        analyticsOrganizations: [],
        analyticsRoutes: [],
        analyticsEvents: [],
        currentSection: "overview"
    };

    var elements = {};

    document.addEventListener("DOMContentLoaded", function() {
        cacheElements();
        bindEvents();
        restoreSession();
    });

    function cacheElements() {
        var ids = [
            "loginView", "dashboardView", "loginForm", "loginUsername", "loginPassword", "loginButton",
            "loginError", "togglePassword", "demoAccess", "demoButtons", "demoContact", "mainNavigation", "sidebarUsername", "sidebarRole",
            "logoutButton", "mobileMenuButton", "breadcrumbRole", "pageTitle", "overviewSection",
            "organizationsSection", "routesSection", "organizationProfileSection", "auditSection", "analyticsSection",
            "createOrganizationButton", "refreshOrganizationsButton", "organizationSearch", "organizationsTableBody",
            "organizationsEmpty", "createRouteButton", "refreshRoutesButton", "routeSearch", "routesTableBody", "gatewayEndpointCard",
            "routesEmpty", "tenantOrganizationCard", "refreshAuditButton", "auditTableBody", "auditEmpty",
            "organizationDialog", "organizationForm", "organizationDialogTitle", "organizationId", "organizationName",
            "organizationSlug", "tenantAdminDialog", "tenantAdminForm", "tenantAdminDialogTitle",
            "tenantAdminOrganization", "tenantAdminOrganizationId", "tenantAdminExists", "tenantAdminUsername",
            "tenantAdminPassword", "tenantAdminEnabled", "deleteTenantAdminButton", "routeDialog", "routeForm",
            "routeDialogTitle", "routePk", "routeId", "routeName", "routePathPattern", "routeTargetBaseUrl",
            "routeTargetPathPrefix", "routeRequestsPerMinute", "routeResponseTimeout", "routeAllowedMethods",
            "routeIdempotency", "routeActive", "addHeaderRuleButton", "headerRulesContainer", "versionsDialog",
            "versionsDialogTitle", "versionsTimeline", "toastContainer"
        ];

        ids.forEach(function(id) {
            elements[id] = document.getElementById(id);
        });
    }

    function bindEvents() {
        elements.loginForm.addEventListener("submit", login);
        elements.togglePassword.addEventListener("click", togglePassword);
        elements.logoutButton.addEventListener("click", logout);
        elements.mobileMenuButton.addEventListener("click", toggleMobileMenu);
        elements.createOrganizationButton.addEventListener("click", function() { openOrganizationDialog(); });
        elements.refreshOrganizationsButton.addEventListener("click", loadOrganizations);
        elements.organizationSearch.addEventListener("input", renderOrganizations);
        elements.organizationsTableBody.addEventListener("click", handleOrganizationAction);
        elements.organizationsTableBody.addEventListener("change", handleOrganizationStatus);
        elements.organizationForm.addEventListener("submit", saveOrganization);
        elements.tenantAdminForm.addEventListener("submit", saveTenantAdmin);
        elements.deleteTenantAdminButton.addEventListener("click", deleteTenantAdmin);
        elements.createRouteButton.addEventListener("click", function() { openRouteDialog(); });
        elements.refreshRoutesButton.addEventListener("click", loadRoutes);
        elements.routeSearch.addEventListener("input", renderRoutes);
        elements.routesTableBody.addEventListener("click", handleRouteAction);
        elements.routeForm.addEventListener("submit", saveRoute);
        elements.addHeaderRuleButton.addEventListener("click", function() { addHeaderRule(); });
        elements.headerRulesContainer.addEventListener("click", removeHeaderRule);
        elements.refreshAuditButton.addEventListener("click", loadAudits);

        document.querySelectorAll(".close-dialog").forEach(function(button) {
            button.addEventListener("click", function() {
                button.closest("dialog").close();
            });
        });

        document.querySelectorAll("dialog").forEach(function(dialog) {
            dialog.addEventListener("click", function(event) {
                if(event.target === dialog) {
                    dialog.close();
                }
            });
        });

        renderDemoButtons();
    }

    function renderDemoButtons() {
        var accounts = Array.isArray(CONFIG.demoAccounts) ? CONFIG.demoAccounts : [];
        var contactEmail = typeof CONFIG.contactEmail === "string" ? CONFIG.contactEmail.trim() : "";
        if(!elements.demoAccess || !elements.demoButtons) {
            return;
        }
        elements.demoButtons.replaceChildren();
        var validAccounts = accounts.filter(function(account) {
            return account && account.username;
        });
        validAccounts.forEach(function(account) {
            var button = document.createElement("button");
            button.type = "button";
            button.className = "chip demo-login";
            button.title = "Fill username: " + account.username;
            button.innerHTML = escapeHtml(account.label || account.username) +
                (account.label && account.label !== account.username
                    ? ' <small>' + escapeHtml(account.username) + '</small>'
                    : "");
            button.addEventListener("click", function() {
                elements.loginUsername.value = account.username;
                elements.loginPassword.value = "";
                elements.loginPassword.focus();
            });
            elements.demoButtons.appendChild(button);
        });
        elements.demoButtons.classList.toggle("hidden", !validAccounts.length);

        if(elements.demoContact) {
            if(contactEmail) {
                var subject = encodeURIComponent("Multi-Service-API-Gateway Demo Access");
                elements.demoContact.innerHTML =
                    'Select an account above to prefill the username. For demo access, email ' +
                    '<a href="mailto:' + escapeAttribute(contactEmail) + '?subject=' + subject + '">' +
                    escapeHtml(contactEmail) + '</a>.';
                elements.demoContact.classList.remove("hidden");
            }
            else {
                elements.demoContact.classList.add("hidden");
            }
        }

        elements.demoAccess.classList.toggle("hidden", !validAccounts.length && !contactEmail);
    }

    function restoreSession() {
        try {
            var saved = JSON.parse(sessionStorage.getItem(SESSION_KEY));
            if(saved && saved.token && saved.role) {
                state.token = saved.token;
                state.username = saved.username;
                state.role = saved.role;
                state.organizationId = saved.organizationId;
                showDashboard();
                return;
            }
        }
        catch(error) {
            sessionStorage.removeItem(SESSION_KEY);
        }
        showLogin();
    }

    async function login(event) {
        event.preventDefault();
        setButtonLoading(elements.loginButton, true, "Signing in...");
        elements.loginError.classList.add("hidden");

        try {
            var response = await api("/api/auth/login", {
                method: "POST",
                body: {
                    username: elements.loginUsername.value.trim(),
                    password: elements.loginPassword.value
                },
                publicRequest: true
            });

            if(response.role !== "PLATFORM_ADMIN" && response.role !== "TENANT_ADMIN") {
                throw new Error("This panel supports platform and tenant administrators only.");
            }

            state.token = response.token;
            state.username = elements.loginUsername.value.trim();
            state.role = response.role;
            state.organizationId = response.organizationId;
            sessionStorage.setItem(SESSION_KEY, JSON.stringify({
                token: state.token,
                username: state.username,
                role: state.role,
                organizationId: state.organizationId
            }));
            elements.loginForm.reset();
            showDashboard();
        }
        catch(error) {
            elements.loginError.textContent = error.message;
            elements.loginError.classList.remove("hidden");
        }
        finally {
            setButtonLoading(elements.loginButton, false, "Sign in");
        }
    }

    function logout(showMessage) {
        sessionStorage.removeItem(SESSION_KEY);
        state.token = null;
        state.username = null;
        state.role = null;
        state.organizationId = null;
        state.organizations = [];
        state.routes = [];
        state.organization = null;
        state.audits = [];
        state.analyticsRange = "all";
        state.analyticsRouteFilter = "";
        state.analyticsSummary = null;
        state.analyticsOrganizations = [];
        state.analyticsRoutes = [];
        state.analyticsEvents = [];
        showLogin();
        if(showMessage !== false) {
            toast("Signed out", "Your browser session has been cleared.");
        }
    }

    function showLogin() {
        elements.dashboardView.classList.add("hidden");
        elements.loginView.classList.remove("hidden");
        setTimeout(function() { elements.loginUsername.focus(); }, 50);
    }

    function showDashboard() {
        elements.loginView.classList.add("hidden");
        elements.dashboardView.classList.remove("hidden");
        elements.sidebarUsername.textContent = state.username;
        elements.sidebarRole.textContent = humanRole(state.role);
        elements.breadcrumbRole.textContent = state.role === "PLATFORM_ADMIN" ? "PLATFORM" : "TENANT";
        buildNavigation();
        navigate("overview");
    }

    function buildNavigation() {
        var icons = {
            overview: '<svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="2" y="2" width="5" height="5" rx="1"/><rect x="9" y="2" width="5" height="5" rx="1"/><rect x="2" y="9" width="5" height="5" rx="1"/><rect x="9" y="9" width="5" height="5" rx="1"/></svg>',
            organizations: '<svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2.5 13.5v-9a1 1 0 0 1 1-1h5a1 1 0 0 1 1 1v9"/><path d="M9.5 7.5h3a1 1 0 0 1 1 1v5"/><path d="M1.5 13.5h13M5 6h2M5 8.5h2M5 11h2"/></svg>',
            routes: '<svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="3" cy="4" r="1.5"/><circle cx="3" cy="12" r="1.5"/><circle cx="13" cy="8" r="1.5"/><path d="M4.5 4H7a2 2 0 0 1 2 2 2 2 0 0 0 2 2h.5M4.5 12H7a2 2 0 0 0 2-2V8"/></svg>',
            organizationProfile: '<svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M8 1.5 2.5 3.7v4.2c0 3.3 2.3 5.7 5.5 6.6 3.2-.9 5.5-3.3 5.5-6.6V3.7L8 1.5Z"/></svg>',
            analytics: '<svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2.5 13V9.5M6.2 13V6M9.8 13V8M13.5 13V3.5"/></svg>',
            audit: '<svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="8" cy="8" r="6"/><path d="M8 4.8V8l2.2 1.4"/></svg>'
        };
        var items = state.role === "PLATFORM_ADMIN" ? [
            { id: "overview", label: "Overview" },
            { id: "organizations", label: "Organizations" },
            { id: "analytics", label: "Analytics" }
        ] : [
            { id: "overview", label: "Overview" },
            { id: "routes", label: "Routes" },
            { id: "analytics", label: "Analytics" },
            { id: "organizationProfile", label: "My organization" },
            { id: "audit", label: "Audit records" }
        ];

        elements.mainNavigation.replaceChildren();
        items.forEach(function(item) {
            var button = document.createElement("button");
            button.type = "button";
            button.dataset.section = item.id;
            button.innerHTML = icons[item.id] + "<span>" + escapeHtml(item.label) + "</span>";
            button.addEventListener("click", function() { navigate(item.id); });
            elements.mainNavigation.appendChild(button);
        });
    }

    async function navigate(section) {
        state.currentSection = section;
        var sectionMap = {
            overview: elements.overviewSection,
            organizations: elements.organizationsSection,
            routes: elements.routesSection,
            analytics: elements.analyticsSection,
            organizationProfile: elements.organizationProfileSection,
            audit: elements.auditSection
        };
        var titleMap = {
            overview: "Overview",
            organizations: "Organizations",
            routes: "Routes",
            analytics: "Analytics",
            organizationProfile: "My organization",
            audit: "Audit records"
        };

        Object.keys(sectionMap).forEach(function(key) {
            sectionMap[key].classList.toggle("hidden", key !== section);
        });
        elements.mainNavigation.querySelectorAll("button").forEach(function(button) {
            button.classList.toggle("active", button.dataset.section === section);
        });
        elements.pageTitle.textContent = titleMap[section];
        document.querySelector(".sidebar").classList.remove("open");

        try {
            if(section === "overview") {
                await loadOverview();
            }
            else if(section === "organizations") {
                await loadOrganizations();
            }
            else if(section === "routes") {
                await Promise.all([loadRoutes(), loadTenantOrganization(false)]);
            }
            else if(section === "organizationProfile") {
                await loadTenantOrganization();
            }
            else if(section === "analytics") {
                await loadAnalytics();
            }
            else if(section === "audit") {
                await loadAudits();
            }
        }
        catch(error) {
            handlePageError(error);
        }
    }

    async function loadOverview() {
        elements.overviewSection.innerHTML = loadingBlock("Loading control-plane summary...");
        if(state.role === "PLATFORM_ADMIN") {
            await loadOrganizations(false);
            renderPlatformOverview();
        }
        else {
            await Promise.all([loadRoutes(false), loadTenantOrganization(false), loadAudits(false)]);
            renderTenantOverview();
        }
    }

    function renderPlatformOverview() {
        var active = countBy(state.organizations, "status", "ACTIVE");
        var pending = countBy(state.organizations, "status", "PENDING");
        var suspended = countBy(state.organizations, "status", "SUSPENDED");
        var rows = state.organizations.slice(0, 8).map(function(org) {
            var badgeClass = org.status === "ACTIVE" ? "status-active" :
                (org.status === "SUSPENDED" ? "status-suspended" : "status-pending");
            return '<tr>' +
                '<td><div class="cell-primary"><strong>' + escapeHtml(org.name) + '</strong><small>ID ' + org.id + '</small></div></td>' +
                '<td><span class="path-code">/' + escapeHtml(org.slug) + '</span></td>' +
                '<td><span class="status ' + badgeClass + '">' + escapeHtml(org.status) + '</span></td>' +
                '<td class="cell-secondary align-right">' + formatDate(org.createdAt) + '</td>' +
                '</tr>';
        }).join("");

        var tableHtml = state.organizations.length
            ? '<div class="table-scroll"><table>' +
              '<thead><tr><th>Organization</th><th>Slug</th><th>Status</th><th class="align-right">Created</th></tr></thead>' +
              '<tbody>' + rows + '</tbody></table></div>'
            : '<div class="empty-state"><strong>No organizations yet</strong><span>Create an organization to provision your first tenant.</span></div>';

        elements.overviewSection.innerHTML =
            '<div class="section-heading"><div><h1>Control plane overview</h1>' +
            '<p class="muted">Tenant provisioning and lifecycle status.</p></div>' +
            '<button class="button button-primary" type="button" id="overviewPlatformAction">Manage organizations →</button></div>' +
            '<div class="stats-grid">' +
            statCard("Organizations", state.organizations.length, "TOTAL TENANTS") +
            statCard("Active", active, "READY TO CONFIGURE", active ? "active" : "") +
            statCard("Pending", pending, "AWAITING ACTIVATION", pending ? "pending" : "") +
            statCard("Suspended", suspended, "ACCESS DISABLED", suspended ? "suspended" : "") +
            '</div>' +
            '<div class="table-card">' +
            '<div class="panel-header"><h3>Organizations</h3>' +
            '<button class="panel-link" type="button" id="overviewOrgsLink">View all →</button></div>' +
            tableHtml + '</div>';

        document.getElementById("overviewPlatformAction").addEventListener("click", function() { navigate("organizations"); });
        document.getElementById("overviewOrgsLink").addEventListener("click", function() { navigate("organizations"); });
    }

    function renderTenantOverview() {
        var active = state.routes.filter(function(route) { return route.active; }).length;
        var policies = state.routes.filter(function(route) {
            return route.requestsPerMinute || route.idempotencyEnabled || route.headerRules.length;
        }).length;
        var name = state.organization ? state.organization.name : "Your tenant";
        var slug = state.organization && state.organization.slug ? "/" + state.organization.slug : "JWT-scoped workspace";

        var routeRows = state.routes.slice(0, 6).map(function(route) {
            var tags = [];
            if(route.requestsPerMinute) { tags.push(route.requestsPerMinute + "/min"); }
            if(route.idempotencyEnabled) { tags.push("Idempotent"); }
            if(route.headerRules.length) { tags.push(route.headerRules.length + " headers"); }
            if(!tags.length) { tags.push("Base routing"); }
            return '<tr>' +
                '<td><div class="cell-primary"><strong>' + escapeHtml(route.name) + '</strong><small>' + escapeHtml(route.routeId) + ' · ' + escapeHtml(route.allowedMethods.join(", ")) + '</small></div></td>' +
                '<td><span class="path-code">' + escapeHtml(route.pathPattern) + '</span></td>' +
                '<td><div class="policy-tags">' + tags.map(function(tag) { return '<span class="policy-tag">' + escapeHtml(tag) + '</span>'; }).join("") + '</div></td>' +
                '<td><span class="status ' + (route.active ? "status-active" : "status-inactive") + '">' + (route.active ? "ACTIVE" : "INACTIVE") + '</span></td>' +
                '<td class="cell-secondary align-right">v' + route.configurationVersion + '</td>' +
                '</tr>';
        }).join("");

        var routesHtml = state.routes.length
            ? '<div class="table-scroll"><table>' +
              '<thead><tr><th>Route</th><th>Public path</th><th>Policies</th><th>Status</th><th class="align-right">Version</th></tr></thead>' +
              '<tbody>' + routeRows + '</tbody></table></div>'
            : '<div class="empty-state"><strong>No routes configured</strong><span>Create a route to expose an upstream service.</span></div>';

        var auditRows = state.audits.slice(0, 5).map(function(audit) {
            return '<tr>' +
                '<td><div class="cell-primary"><strong>' + escapeHtml(audit.action) + '</strong><small>' + audit.durationMs + ' ms</small></div></td>' +
                '<td><div class="cell-primary"><strong>' + escapeHtml(audit.resourceType) + '</strong><small>' + escapeHtml(audit.resourceId) + '</small></div></td>' +
                '<td class="cell-secondary">' + escapeHtml(audit.actor) + '</td>' +
                '<td class="cell-secondary align-right">' + formatDateTime(audit.createdAt) + '</td>' +
                '</tr>';
        }).join("");

        var auditHtml = state.audits.length
            ? '<div class="table-scroll"><table>' +
              '<thead><tr><th>Action</th><th>Resource</th><th>Actor</th><th class="align-right">Time</th></tr></thead>' +
              '<tbody>' + auditRows + '</tbody></table></div>'
            : '<div class="empty-state"><strong>No audit records</strong><span>Control-plane changes will appear here.</span></div>';

        elements.overviewSection.innerHTML =
            '<div class="section-heading"><div><h1>' + escapeHtml(name) + '</h1>' +
            '<p class="muted">' + escapeHtml(slug) + ' · Tenant gateway configuration</p></div>' +
            '<button class="button button-primary" type="button" id="overviewTenantAction">Manage routes →</button></div>' +
            '<div class="stats-grid">' +
            statCard("Routes", state.routes.length, "TOTAL CONFIGURED") +
            statCard("Active", active, "LIVE ON GATEWAY", active ? "active" : "") +
            statCard("Policy-enabled", policies, "RATE / HEADER / IDEMP.") +
            statCard("Audit records", state.audits.length, "RECORDED MUTATIONS") +
            '</div>' +
            '<div class="overview-panels">' +
            '<div class="table-card"><div class="panel-header"><h3>Configured routes</h3>' +
            '<button class="panel-link" type="button" id="overviewRoutesLink">View all →</button></div>' +
            routesHtml + '</div>' +
            '<div class="table-card"><div class="panel-header"><h3>Recent activity</h3>' +
            '<button class="panel-link" type="button" id="overviewAuditLink">View all →</button></div>' +
            auditHtml + '</div>' +
            '</div>';

        document.getElementById("overviewTenantAction").addEventListener("click", function() { navigate("routes"); });
        document.getElementById("overviewRoutesLink").addEventListener("click", function() { navigate("routes"); });
        document.getElementById("overviewAuditLink").addEventListener("click", function() { navigate("audit"); });
    }

    async function loadOrganizations(render) {
        state.organizations = await api("/api/platform/organizations");
        if(render !== false) {
            renderOrganizations();
        }
    }

    function renderOrganizations() {
        var query = elements.organizationSearch.value.trim().toLowerCase();
        var organizations = state.organizations.filter(function(organization) {
            return !query || organization.name.toLowerCase().indexOf(query) >= 0 ||
                organization.slug.toLowerCase().indexOf(query) >= 0;
        });

        elements.organizationsTableBody.innerHTML = organizations.map(function(organization) {
            return '<tr>' +
                '<td><div class="cell-primary"><strong>' + escapeHtml(organization.name) + '</strong><small>ID ' + organization.id + '</small></div></td>' +
                '<td><span class="path-code">/' + escapeHtml(organization.slug) + '</span></td>' +
                '<td><select class="status-select" data-action="status" data-id="' + organization.id + '" aria-label="Status for ' + escapeAttribute(organization.name) + '">' +
                statusOptions(organization.status) + '</select></td>' +
                '<td class="cell-secondary">' + formatDate(organization.createdAt) + '</td>' +
                '<td class="align-right"><div class="row-actions">' +
                '<button class="row-action" data-action="admin" data-id="' + organization.id + '">Admin</button>' +
                '<button class="row-action" data-action="edit" data-id="' + organization.id + '">Edit</button>' +
                '<button class="row-action danger" data-action="delete" data-id="' + organization.id + '">Delete</button>' +
                '</div></td></tr>';
        }).join("");

        elements.organizationsEmpty.classList.toggle("hidden", organizations.length !== 0);
        elements.organizationsTableBody.closest(".table-scroll").classList.toggle("hidden", organizations.length === 0);
    }

    function handleOrganizationAction(event) {
        var button = event.target.closest("button[data-action]");
        if(!button) {
            return;
        }
        var organization = findById(state.organizations, button.dataset.id);
        if(!organization) {
            return;
        }
        if(button.dataset.action === "edit") {
            openOrganizationDialog(organization);
        }
        else if(button.dataset.action === "admin") {
            openTenantAdminDialog(organization);
        }
        else if(button.dataset.action === "delete") {
            deleteOrganization(organization);
        }
    }

    async function handleOrganizationStatus(event) {
        var select = event.target.closest('select[data-action="status"]');
        if(!select) {
            return;
        }
        var organization = findById(state.organizations, select.dataset.id);
        var oldStatus = organization.status;
        try {
            await api("/api/platform/organizations/" + organization.id + "/status", {
                method: "PATCH",
                body: { status: select.value }
            });
            organization.status = select.value;
            toast("Status updated", organization.name + " is now " + select.value.toLowerCase() + ".");
        }
        catch(error) {
            select.value = oldStatus;
            toast("Could not update status", error.message, true);
        }
    }

    function openOrganizationDialog(organization) {
        elements.organizationForm.reset();
        elements.organizationId.value = organization ? organization.id : "";
        elements.organizationName.value = organization ? organization.name : "";
        elements.organizationSlug.value = organization ? organization.slug : "";
        elements.organizationDialogTitle.textContent = organization ? "Edit organization" : "New organization";
        elements.organizationDialog.showModal();
        setTimeout(function() { elements.organizationName.focus(); }, 30);
    }

    async function saveOrganization(event) {
        event.preventDefault();
        var id = elements.organizationId.value;
        var submit = event.submitter;
        setButtonLoading(submit, true, "Saving...");
        try {
            await api("/api/platform/organizations" + (id ? "/" + id : ""), {
                method: id ? "PUT" : "POST",
                body: {
                    name: elements.organizationName.value.trim(),
                    slug: elements.organizationSlug.value.trim()
                }
            });
            elements.organizationDialog.close();
            await loadOrganizations();
            toast(id ? "Organization updated" : "Organization created",
                elements.organizationName.value.trim() + " has been saved.");
        }
        catch(error) {
            toast("Could not save organization", error.message, true);
        }
        finally {
            setButtonLoading(submit, false, "Save organization");
        }
    }

    async function deleteOrganization(organization) {
        if(!window.confirm("Soft-delete " + organization.name + "? Its tenant administrator will no longer be able to log in.")) {
            return;
        }
        try {
            await api("/api/platform/organizations/" + organization.id, { method: "DELETE" });
            await loadOrganizations();
            toast("Organization deleted", organization.name + " was soft-deleted.");
        }
        catch(error) {
            toast("Could not delete organization", error.message, true);
        }
    }

    async function openTenantAdminDialog(organization) {
        elements.tenantAdminForm.reset();
        elements.tenantAdminOrganizationId.value = organization.id;
        elements.tenantAdminOrganization.textContent = organization.name + " · /" + organization.slug;
        elements.tenantAdminDialogTitle.textContent = "Tenant administrator";
        elements.tenantAdminEnabled.checked = true;
        elements.tenantAdminExists.value = "false";
        elements.deleteTenantAdminButton.classList.add("hidden");
        elements.tenantAdminDialog.showModal();

        try {
            var admin = await api("/api/platform/organizations/" + organization.id + "/tenant-admin", {
                allow404: true
            });
            if(admin) {
                elements.tenantAdminExists.value = "true";
                elements.tenantAdminUsername.value = admin.username;
                elements.tenantAdminEnabled.checked = admin.enabled;
                elements.deleteTenantAdminButton.classList.remove("hidden");
                elements.tenantAdminPassword.placeholder = "Enter a new password";
            }
            else {
                elements.tenantAdminPassword.placeholder = "Minimum 8 characters";
            }
            elements.tenantAdminUsername.focus();
        }
        catch(error) {
            elements.tenantAdminDialog.close();
            toast("Could not load administrator", error.message, true);
        }
    }

    async function saveTenantAdmin(event) {
        event.preventDefault();
        var organizationId = elements.tenantAdminOrganizationId.value;
        var exists = elements.tenantAdminExists.value === "true";
        var submit = event.submitter;
        setButtonLoading(submit, true, "Saving...");
        try {
            await api("/api/platform/organizations/" + organizationId + "/tenant-admin", {
                method: exists ? "PUT" : "POST",
                body: {
                    username: elements.tenantAdminUsername.value.trim(),
                    password: elements.tenantAdminPassword.value,
                    enabled: elements.tenantAdminEnabled.checked
                }
            });
            elements.tenantAdminDialog.close();
            toast(exists ? "Administrator updated" : "Administrator created",
                elements.tenantAdminUsername.value.trim() + " can use the tenant panel.");
        }
        catch(error) {
            toast("Could not save administrator", error.message, true);
        }
        finally {
            setButtonLoading(submit, false, "Save administrator");
        }
    }

    async function deleteTenantAdmin() {
        var organizationId = elements.tenantAdminOrganizationId.value;
        if(!window.confirm("Delete this tenant administrator? This cannot be undone.")) {
            return;
        }
        try {
            await api("/api/platform/organizations/" + organizationId + "/tenant-admin", { method: "DELETE" });
            elements.tenantAdminDialog.close();
            toast("Administrator deleted", "The management account has been removed.");
        }
        catch(error) {
            toast("Could not delete administrator", error.message, true);
        }
    }

    async function loadRoutes(render) {
        state.routes = await api("/api/tenant/routes");
        if(render !== false) {
            renderRoutes();
        }
    }

    function renderRoutes() {
        renderGatewayEndpointCard();
        var query = elements.routeSearch.value.trim().toLowerCase();
        var routes = state.routes.filter(function(route) {
            return !query || route.routeId.toLowerCase().indexOf(query) >= 0 ||
                route.name.toLowerCase().indexOf(query) >= 0 || route.pathPattern.toLowerCase().indexOf(query) >= 0;
        });

        elements.routesTableBody.innerHTML = routes.map(function(route) {
            var fullUrl = publicEndpointUrl(route.pathPattern);
            var tags = [];
            if(route.requestsPerMinute) { tags.push(route.requestsPerMinute + "/min"); }
            if(route.idempotencyEnabled) { tags.push("Idempotent"); }
            if(route.headerRules.length) { tags.push(route.headerRules.length + " headers"); }
            if(!tags.length) { tags.push("Base routing"); }
            return '<tr>' +
                '<td><div class="cell-primary"><strong>' + escapeHtml(route.name) + '</strong><small>' + escapeHtml(route.routeId) + ' · ' + escapeHtml(route.allowedMethods.join(", ")) + '</small></div></td>' +
                '<td><div class="endpoint-cell"><span class="path-code" title="' + escapeAttribute(fullUrl) + '">' + escapeHtml(route.pathPattern) + '</span>' +
                '<button class="copy-inline" type="button" data-action="copy-url" data-id="' + route.id + '" title="Copy full gateway URL">Copy URL</button></div></td>' +
                '<td><div class="policy-tags">' + tags.map(function(tag) { return '<span class="policy-tag">' + escapeHtml(tag) + '</span>'; }).join("") + '</div></td>' +
                '<td><span class="status ' + (route.active ? "status-active" : "status-inactive") + '">' + (route.active ? "ACTIVE" : "INACTIVE") + '</span></td>' +
                '<td class="cell-secondary">v' + route.configurationVersion + '</td>' +
                '<td class="align-right"><div class="row-actions">' +
                '<button class="row-action" data-action="versions" data-id="' + route.id + '">Versions</button>' +
                '<button class="row-action" data-action="toggle" data-id="' + route.id + '">' + (route.active ? "Deactivate" : "Activate") + '</button>' +
                '<button class="row-action" data-action="edit" data-id="' + route.id + '">Edit</button>' +
                '<button class="row-action danger" data-action="delete" data-id="' + route.id + '">Delete</button>' +
                '</div></td></tr>';
        }).join("");

        elements.routesEmpty.classList.toggle("hidden", routes.length !== 0);
        elements.routesTableBody.closest(".table-scroll").classList.toggle("hidden", routes.length === 0);
    }

    function renderGatewayEndpointCard() {
        if(!elements.gatewayEndpointCard) {
            return;
        }
        var prefix = state.organization && state.organization.slug ? "/" + state.organization.slug : "/your-org";
        var exampleUrl = publicEndpointUrl(prefix + "/...");
        elements.gatewayEndpointCard.innerHTML =
            '<div class="endpoint-card-body">' +
            '<span class="eyebrow">PUBLIC GATEWAY URL</span>' +
            '<div class="endpoint-card-url"><code>' + escapeHtml(GATEWAY_BASE_URL) + '</code>' +
            '<small>Clients call <span>' + escapeHtml(exampleUrl) + '</span></small></div>' +
            '</div>' +
            '<button class="button button-quiet" type="button" id="copyGatewayBaseButton">Copy base URL</button>';
        document.getElementById("copyGatewayBaseButton").addEventListener("click", function() {
            copyText(GATEWAY_BASE_URL, "Gateway base URL copied");
        });
    }

    function publicEndpointUrl(pathPattern) {
        var path = (pathPattern || "/").trim();
        if(path.charAt(0) !== "/") {
            path = "/" + path;
        }
        return GATEWAY_BASE_URL + path;
    }

    async function copyText(text, successTitle) {
        try {
            if(navigator.clipboard && navigator.clipboard.writeText) {
                await navigator.clipboard.writeText(text);
            }
            else {
                var input = document.createElement("textarea");
                input.value = text;
                input.style.position = "fixed";
                input.style.opacity = "0";
                document.body.appendChild(input);
                input.select();
                document.execCommand("copy");
                document.body.removeChild(input);
            }
            toast(successTitle, text);
        }
        catch(error) {
            toast("Copy failed", "Select and copy: " + text, true);
        }
    }

    function handleRouteAction(event) {
        var button = event.target.closest("button[data-action]");
        if(!button) {
            return;
        }
        var route = findById(state.routes, button.dataset.id);
        if(!route) {
            return;
        }
        if(button.dataset.action === "copy-url") {
            copyText(publicEndpointUrl(route.pathPattern), "Endpoint URL copied");
        }
        else if(button.dataset.action === "edit") {
            openRouteDialog(route);
        }
        else if(button.dataset.action === "toggle") {
            toggleRoute(route);
        }
        else if(button.dataset.action === "versions") {
            showVersions(route);
        }
        else if(button.dataset.action === "delete") {
            deleteRoute(route);
        }
    }

    function openRouteDialog(route) {
        elements.routeForm.reset();
        elements.headerRulesContainer.replaceChildren();
        elements.routePk.value = route ? route.id : "";
        elements.routeDialogTitle.textContent = route ? "Edit route" : "New route";
        elements.routeId.value = route ? route.routeId : "";
        elements.routeId.disabled = Boolean(route);
        elements.routeName.value = route ? route.name : "";
        elements.routePathPattern.value = route ? route.pathPattern : defaultRoutePath();
        elements.routeTargetBaseUrl.value = route ? route.targetBaseUrl : "";
        elements.routeTargetPathPrefix.value = route ? route.targetPathPrefix : "/";
        elements.routeRequestsPerMinute.value = route && route.requestsPerMinute ? route.requestsPerMinute : "";
        elements.routeResponseTimeout.value = route ? route.responseTimeoutMs : 3000;
        elements.routeAllowedMethods.value = route ? route.allowedMethods.join(", ") : "GET";
        elements.routeIdempotency.checked = route ? route.idempotencyEnabled : false;
        elements.routeActive.checked = route ? route.active : false;
        if(route) {
            route.headerRules.forEach(addHeaderRule);
        }
        elements.routeDialog.showModal();
        setTimeout(function() { (route ? elements.routeName : elements.routeId).focus(); }, 30);
    }

    function addHeaderRule(rule) {
        var row = document.createElement("div");
        row.className = "rule-row";
        row.innerHTML =
            '<select class="rule-direction" aria-label="Header direction"><option value="REQUEST">Request</option><option value="RESPONSE">Response</option></select>' +
            '<select class="rule-action" aria-label="Header action"><option value="ADD">Add</option><option value="REMOVE">Remove</option></select>' +
            '<input class="rule-name" placeholder="Header name" maxlength="200" aria-label="Header name" required>' +
            '<input class="rule-value" placeholder="Header value" maxlength="2000" aria-label="Header value">' +
            '<button class="icon-button remove-rule" type="button" aria-label="Remove header rule">×</button>';
        row.querySelector(".rule-direction").value = rule && rule.direction ? rule.direction : "REQUEST";
        row.querySelector(".rule-action").value = rule && rule.action ? rule.action : "ADD";
        row.querySelector(".rule-name").value = rule && rule.headerName ? rule.headerName : "";
        row.querySelector(".rule-value").value = rule && rule.headerValue ? rule.headerValue : "";
        elements.headerRulesContainer.appendChild(row);
    }

    function removeHeaderRule(event) {
        var button = event.target.closest(".remove-rule");
        if(button) {
            button.closest(".rule-row").remove();
        }
    }

    async function saveRoute(event) {
        event.preventDefault();
        var id = elements.routePk.value;
        var methods = elements.routeAllowedMethods.value.split(",").map(function(method) {
            return method.trim().toUpperCase();
        }).filter(Boolean);
        var headerRules = Array.prototype.map.call(elements.headerRulesContainer.querySelectorAll(".rule-row"), function(row) {
            var action = row.querySelector(".rule-action").value;
            return {
                direction: row.querySelector(".rule-direction").value,
                action: action,
                headerName: row.querySelector(".rule-name").value.trim(),
                headerValue: action === "REMOVE" ? null : row.querySelector(".rule-value").value.trim()
            };
        });
        var body = {
            routeId: elements.routeId.value.trim(),
            name: elements.routeName.value.trim(),
            pathPattern: elements.routePathPattern.value.trim(),
            targetBaseUrl: elements.routeTargetBaseUrl.value.trim(),
            targetPathPrefix: elements.routeTargetPathPrefix.value.trim(),
            requestsPerMinute: elements.routeRequestsPerMinute.value ? Number(elements.routeRequestsPerMinute.value) : null,
            responseTimeoutMs: Number(elements.routeResponseTimeout.value),
            idempotencyEnabled: elements.routeIdempotency.checked,
            active: elements.routeActive.checked,
            allowedMethods: methods,
            headerRules: headerRules
        };
        var submit = event.submitter;
        setButtonLoading(submit, true, "Saving...");
        try {
            await api("/api/tenant/routes" + (id ? "/" + id : ""), {
                method: id ? "PUT" : "POST",
                body: body
            });
            elements.routeDialog.close();
            await loadRoutes();
            toast(id ? "Route updated" : "Route created", body.routeId + " was saved as a new configuration version.");
        }
        catch(error) {
            toast("Could not save route", error.message, true);
        }
        finally {
            setButtonLoading(submit, false, "Save route");
        }
    }

    async function toggleRoute(route) {
        try {
            await api("/api/tenant/routes/" + route.id + "/status", {
                method: "PATCH",
                body: { active: !route.active }
            });
            await loadRoutes();
            toast(route.active ? "Route deactivated" : "Route activated",
                route.routeId + " received a new configuration version.");
        }
        catch(error) {
            toast("Could not change route status", error.message, true);
        }
    }

    async function deleteRoute(route) {
        if(!window.confirm("Delete route " + route.routeId + "? Its configuration history will remain available.")) {
            return;
        }
        try {
            await api("/api/tenant/routes/" + route.id, { method: "DELETE" });
            await loadRoutes();
            toast("Route deleted", route.routeId + " was removed; its version history was retained.");
        }
        catch(error) {
            toast("Could not delete route", error.message, true);
        }
    }

    async function showVersions(route) {
        elements.versionsDialogTitle.textContent = route.routeId + " versions";
        elements.versionsTimeline.innerHTML = loadingBlock("Loading route history...");
        elements.versionsDialog.showModal();
        try {
            var versions = await api("/api/tenant/route-versions/" + encodeURIComponent(route.routeId));
            if(!versions.length) {
                elements.versionsTimeline.innerHTML = '<div class="empty-state"><strong>No versions found</strong><span>This route has no history yet.</span></div>';
                return;
            }
            elements.versionsTimeline.innerHTML = versions.map(function(version) {
                return '<article class="timeline-item"><div><h3>Version ' + version.versionNumber + ' · ' + escapeHtml(version.changeType) + '</h3>' +
                    '<p>' + formatDateTime(version.createdAt) + '</p><details><summary>View JSON snapshot</summary><pre>' +
                    escapeHtml(prettyJson(version.configurationSnapshot)) + '</pre></details></div>' +
                    '<span class="status status-active">v' + version.versionNumber + '</span></article>';
            }).join("");
        }
        catch(error) {
            elements.versionsDialog.close();
            toast("Could not load versions", error.message, true);
        }
    }

    async function loadTenantOrganization(render) {
        state.organization = await api("/api/tenant/organization");
        if(render !== false) {
            renderTenantOrganization();
        }
    }

    function renderTenantOrganization() {
        var organization = state.organization;
        var badgeClass = organization.status === "ACTIVE" ? "status-active" :
            (organization.status === "SUSPENDED" ? "status-suspended" : "status-pending");
        elements.tenantOrganizationCard.innerHTML =
            '<article class="profile-card">' +
            '<div class="profile-header">' +
            '<div><h2>' + escapeHtml(organization.name) + '</h2>' +
            '<span class="path-code">/' + escapeHtml(organization.slug) + '</span></div>' +
            '<span class="status ' + badgeClass + '">' + escapeHtml(organization.status) + '</span>' +
            '</div>' +
            '<div class="profile-meta">' +
            '<div><span>ORGANIZATION ID</span><strong>' + organization.id + '</strong></div>' +
            '<div><span>SLUG</span><strong>/' + escapeHtml(organization.slug) + '</strong></div>' +
            '<div><span>GATEWAY BASE URL</span><strong class="mono-value">' + escapeHtml(GATEWAY_BASE_URL) + '</strong></div>' +
            '<div><span>CREATED</span><strong>' + formatDate(organization.createdAt) + '</strong></div>' +
            '</div>' +
            '</article>' +
            '<form id="tenantOrganizationForm" class="profile-card profile-form">' +
            '<div class="profile-form-body">' +
            '<div><h3>Display name</h3>' +
            '<p>This name appears across the control plane and overview.</p></div>' +
            '<label class="field"><input id="tenantOrganizationName" maxlength="150" value="' + escapeAttribute(organization.name) + '" aria-label="Organization name" required></label>' +
            '</div>' +
            '<div class="profile-form-footer">' +
            '<span>URL slug and lifecycle status are platform-controlled.</span>' +
            '<button class="button button-primary" type="submit">Save changes</button>' +
            '</div>' +
            '</form>';
        document.getElementById("tenantOrganizationForm").addEventListener("submit", saveTenantOrganization);
    }

    async function saveTenantOrganization(event) {
        event.preventDefault();
        var submit = event.submitter;
        var name = document.getElementById("tenantOrganizationName").value.trim();
        setButtonLoading(submit, true, "Saving...");
        try {
            await api("/api/tenant/organization", { method: "PUT", body: { name: name } });
            await loadTenantOrganization();
            toast("Organization updated", "The display name is now " + name + ".");
        }
        catch(error) {
            toast("Could not update organization", error.message, true);
        }
        finally {
            setButtonLoading(submit, false, "Save changes");
        }
    }

    async function loadAudits(render) {
        state.audits = await api("/api/tenant/audit-records");
        if(render !== false) {
            renderAudits();
        }
    }

    function renderAudits() {
        elements.auditTableBody.innerHTML = state.audits.map(function(audit) {
            return '<tr><td><div class="cell-primary"><strong>' + escapeHtml(audit.action) + '</strong><small>' + audit.durationMs + ' ms</small></div></td>' +
                '<td><div class="cell-primary"><strong>' + escapeHtml(audit.resourceType) + '</strong><small>' + escapeHtml(audit.resourceId) + '</small></div></td>' +
                '<td>' + escapeHtml(audit.actor) + '</td><td><span class="status status-active">' + escapeHtml(audit.result) + '</span></td>' +
                '<td class="cell-secondary">' + escapeHtml(audit.correlationId || "—") + '</td>' +
                '<td class="cell-secondary">' + formatDateTime(audit.createdAt) + '</td></tr>';
        }).join("");
        elements.auditEmpty.classList.toggle("hidden", state.audits.length !== 0);
        elements.auditTableBody.closest(".table-scroll").classList.toggle("hidden", state.audits.length === 0);
    }

    function analyticsQueryString(extra) {
        var params = new URLSearchParams();
        var from = rangeStartIso(state.analyticsRange);
        if(from) {
            params.set("from", from);
        }
        if(extra) {
            Object.keys(extra).forEach(function(key) {
                if(extra[key] !== null && extra[key] !== undefined && extra[key] !== "") {
                    params.set(key, extra[key]);
                }
            });
        }
        var qs = params.toString();
        return qs ? "?" + qs : "";
    }

    function rangeStartIso(range) {
        if(!range || range === "all") {
            return null;
        }
        var now = new Date();
        if(range === "24h") {
            now.setHours(now.getHours() - 24);
        }
        else if(range === "7d") {
            now.setDate(now.getDate() - 7);
        }
        else if(range === "30d") {
            now.setDate(now.getDate() - 30);
        }
        return toLocalIso(now);
    }

    function toLocalIso(date) {
        function pad(n) { return String(n).padStart(2, "0"); }
        return date.getFullYear() + "-" + pad(date.getMonth() + 1) + "-" + pad(date.getDate()) +
            "T" + pad(date.getHours()) + ":" + pad(date.getMinutes()) + ":" + pad(date.getSeconds());
    }

    function rangeOptionsHtml() {
        var options = [
            { value: "all", label: "All time" },
            { value: "24h", label: "Last 24 hours" },
            { value: "7d", label: "Last 7 days" },
            { value: "30d", label: "Last 30 days" }
        ];
        return options.map(function(option) {
            return '<option value="' + option.value + '"' +
                (state.analyticsRange === option.value ? " selected" : "") + '>' +
                option.label + '</option>';
        }).join("");
    }

    function statusBadgeClass(code) {
        if(code >= 500) { return "status-suspended"; }
        if(code >= 400) { return "status-pending"; }
        if(code >= 200) { return "status-active"; }
        return "status-inactive";
    }

    function outcomeStripHtml(summary) {
        var total = summary.totalRequests || 0;
        var ok = summary.successCount || 0;
        var rl = summary.rateLimitedCount || 0;
        var otherErr = Math.max((summary.errorCount || 0) - rl, 0);

        var okPct = total > 0 ? (ok / total) * 100 : 0;
        var errPct = total > 0 ? (otherErr / total) * 100 : 0;
        var rlPct = total > 0 ? (rl / total) * 100 : 0;

        return '<div class="outcome-strip">' +
            '<div class="outcome-strip-head">' +
            '<strong>Traffic distribution</strong>' +
            '<div class="outcome-legend">' +
            '<span><i class="outcome-bar-ok"></i>Success ' + ok + '</span>' +
            '<span><i class="outcome-bar-err"></i>Errors ' + otherErr + '</span>' +
            '<span><i class="outcome-bar-rl"></i>Rate limited ' + rl + '</span>' +
            '</div></div>' +
            '<div class="outcome-bar" aria-label="Traffic outcome distribution">' +
            (ok > 0 ? '<span class="outcome-bar-ok" style="width:' + okPct.toFixed(1) + '%"></span>' : '') +
            (otherErr > 0 ? '<span class="outcome-bar-err" style="width:' + errPct.toFixed(1) + '%"></span>' : '') +
            (rl > 0 ? '<span class="outcome-bar-rl" style="width:' + rlPct.toFixed(1) + '%"></span>' : '') +
            '</div></div>';
    }

    function metricShareCell(count, maxCount, isUnmatched) {
        var pct = maxCount > 0 ? Math.max(Math.round((count / maxCount) * 100), count > 0 ? 5 : 0) : 0;
        var fillClass = isUnmatched ? "metric-share-fill is-unmatched" : "metric-share-fill";
        return '<div class="metric-share">' +
            '<span class="cell-secondary">' + count + '</span>' +
            '<div class="metric-share-track"><span class="' + fillClass + '" style="width:' + pct + '%"></span></div>' +
            '</div>';
    }

    async function loadAnalytics() {
        elements.analyticsSection.innerHTML = loadingBlock("Loading analytics...");
        var qs = analyticsQueryString();

        if(state.role === "PLATFORM_ADMIN") {
            var orgPromise = state.organizations.length ? Promise.resolve() : loadOrganizations(false);
            var platformResults = await Promise.all([
                api("/api/analytics/platform/summary" + qs, { baseUrl: ANALYTICS_BASE_URL }),
                api("/api/analytics/platform/organizations" + qs, { baseUrl: ANALYTICS_BASE_URL }),
                orgPromise
            ]);
            state.analyticsSummary = platformResults[0];
            state.analyticsOrganizations = platformResults[1] || [];
            renderPlatformAnalytics();
        }
        else {
            var eventQs = analyticsQueryString({ routeId: state.analyticsRouteFilter, limit: 50 });
            var tenantResults = await Promise.all([
                api("/api/analytics/summary" + qs, { baseUrl: ANALYTICS_BASE_URL }),
                api("/api/analytics/routes" + qs, { baseUrl: ANALYTICS_BASE_URL }),
                api("/api/analytics/events" + eventQs, { baseUrl: ANALYTICS_BASE_URL })
            ]);
            state.analyticsSummary = tenantResults[0];
            state.analyticsRoutes = tenantResults[1] || [];
            state.analyticsEvents = tenantResults[2] || [];
            renderTenantAnalytics();
        }
    }

    function renderPlatformAnalytics() {
        var summary = state.analyticsSummary || {
            totalRequests: 0, successCount: 0, errorCount: 0,
            errorRatePercent: 0, rateLimitedCount: 0, idempotencyReplayedCount: 0, avgDurationMs: 0
        };
        var orgMap = {};
        state.organizations.forEach(function(org) {
            orgMap[String(org.id)] = org;
        });

        var maxOrgRequests = state.analyticsOrganizations.reduce(function(max, item) {
            return Math.max(max, item.totalRequests || 0);
        }, 0);

        var rows = state.analyticsOrganizations.map(function(item) {
            var isUnmatched = item.organizationId === null || item.organizationId === undefined;
            var org = isUnmatched ? null : orgMap[String(item.organizationId)];
            var label = isUnmatched
                ? '<div class="cell-primary"><strong>Unmatched traffic</strong><small>No active route (404)</small></div>'
                : '<div class="cell-primary"><strong>' + escapeHtml(org ? org.name : "Organization #" + item.organizationId) +
                  '</strong><small>' + escapeHtml(org ? "/" + org.slug : "ID " + item.organizationId) + '</small></div>';
            var errorTone = item.errorCount > 0 ? "status-pending" : "status-active";
            return '<tr>' +
                '<td>' + label + '</td>' +
                '<td>' + metricShareCell(item.totalRequests, maxOrgRequests, isUnmatched) + '</td>' +
                '<td><span class="status ' + errorTone + '">' + item.errorCount + '</span></td>' +
                '<td class="cell-secondary">' + item.rateLimitedCount + '</td>' +
                '<td class="cell-secondary">' + item.idempotencyReplayedCount + '</td>' +
                '<td class="cell-secondary align-right">' + item.avgDurationMs + ' ms</td>' +
                '</tr>';
        }).join("");

        var tableHtml = state.analyticsOrganizations.length
            ? '<div class="table-scroll"><table>' +
              '<thead><tr><th>Organization</th><th>Requests</th><th>Errors</th><th>Rate limited</th><th>Replays</th><th class="align-right">Avg latency</th></tr></thead>' +
              '<tbody>' + rows + '</tbody></table></div>'
            : '<div class="empty-state"><strong>No traffic recorded yet</strong><span>Gateway metrics will appear here once requests flow through.</span></div>';

        elements.analyticsSection.innerHTML =
            '<div class="section-heading">' +
            '<div><p class="eyebrow">PLATFORM HEALTH</p><h1>Gateway analytics</h1>' +
            '<p class="muted">Global request volume, error rates, and tenant usage.</p></div>' +
            '<div class="row-actions">' +
            '<select id="analyticsRangeSelect" class="status-select" aria-label="Time range">' + rangeOptionsHtml() + '</select>' +
            '<button id="refreshAnalyticsButton" class="button button-quiet" type="button">Refresh</button>' +
            '</div></div>' +
            '<div class="stats-grid">' +
            statCard("Total requests", summary.totalRequests, summary.successCount + " SUCCEEDED") +
            statCard("Error rate", summary.errorRatePercent + "%", summary.errorCount + " ERRORS", summary.errorCount > 0 ? "pending" : "active") +
            statCard("Rate limited", summary.rateLimitedCount, "HTTP 429 BLOCKED", summary.rateLimitedCount > 0 ? "suspended" : "") +
            statCard("Avg latency", summary.avgDurationMs + " ms", summary.idempotencyReplayedCount + " REPLAYS") +
            '</div>' +
            outcomeStripHtml(summary) +
            '<div class="table-card">' +
            '<div class="panel-header"><h3>Traffic by organization</h3></div>' +
            tableHtml + '</div>';

        document.getElementById("analyticsRangeSelect").addEventListener("change", function(event) {
            state.analyticsRange = event.target.value;
            loadAnalytics().catch(handlePageError);
        });
        document.getElementById("refreshAnalyticsButton").addEventListener("click", function() {
            loadAnalytics().catch(handlePageError);
        });
    }

    function renderTenantAnalytics() {
        var summary = state.analyticsSummary || {
            totalRequests: 0, successCount: 0, errorCount: 0,
            errorRatePercent: 0, rateLimitedCount: 0, idempotencyReplayedCount: 0, avgDurationMs: 0
        };

        var maxRouteRequests = state.analyticsRoutes.reduce(function(max, item) {
            return Math.max(max, item.totalRequests || 0);
        }, 0);

        var routeRows = state.analyticsRoutes.map(function(item) {
            var errorTone = item.errorCount > 0 ? "status-pending" : "status-active";
            return '<tr>' +
                '<td><span class="path-code">' + escapeHtml(item.routeId) + '</span></td>' +
                '<td>' + metricShareCell(item.totalRequests, maxRouteRequests, false) + '</td>' +
                '<td><span class="status ' + errorTone + '">' + item.errorCount + '</span></td>' +
                '<td class="cell-secondary">' + item.rateLimitedCount + '</td>' +
                '<td class="cell-secondary">' + item.idempotencyReplayedCount + '</td>' +
                '<td class="cell-secondary align-right">' + item.avgDurationMs + ' ms</td>' +
                '</tr>';
        }).join("");

        var routeTableHtml = state.analyticsRoutes.length
            ? '<div class="table-scroll"><table>' +
              '<thead><tr><th>Route</th><th>Requests</th><th>Errors</th><th>Rate limited</th><th>Replays</th><th class="align-right">Avg latency</th></tr></thead>' +
              '<tbody>' + routeRows + '</tbody></table></div>'
            : '<div class="empty-state"><strong>No route traffic yet</strong><span>Requests matching your routes will appear here.</span></div>';

        var routeOptions = '<option value="">All routes</option>' + state.analyticsRoutes.map(function(item) {
            return '<option value="' + escapeAttribute(item.routeId) + '"' +
                (state.analyticsRouteFilter === item.routeId ? " selected" : "") + '>' +
                escapeHtml(item.routeId) + '</option>';
        }).join("");

        var eventRows = state.analyticsEvents.map(function(ev) {
            var tags = '<span class="policy-tag">' + escapeHtml(ev.outcome) + '</span>';
            if(ev.idempotencyReplayed) {
                tags += ' <span class="policy-tag">Replayed</span>';
            }
            return '<tr>' +
                '<td><div class="request-row-main"><span class="method-pill">' + escapeHtml(ev.method) +
                '</span><span class="request-row-path">' + escapeHtml(ev.path) + '</span></div></td>' +
                '<td><span class="path-code">' + escapeHtml(ev.routeId || "—") + '</span></td>' +
                '<td><span class="status ' + statusBadgeClass(ev.statusCode) + '">' + ev.statusCode + '</span></td>' +
                '<td><div class="policy-tags">' + tags + '</div></td>' +
                '<td class="cell-secondary">' + ev.durationMs + ' ms</td>' +
                '<td class="cell-secondary">' + escapeHtml(ev.correlationId || "—") + '</td>' +
                '<td class="cell-secondary align-right">' + formatDateTime(ev.occurredAt) + '</td>' +
                '</tr>';
        }).join("");

        var eventTableHtml = state.analyticsEvents.length
            ? '<div class="table-scroll"><table>' +
              '<thead><tr><th>Request</th><th>Route</th><th>Status</th><th>Outcome</th><th>Latency</th><th>Correlation ID</th><th class="align-right">Time</th></tr></thead>' +
              '<tbody>' + eventRows + '</tbody></table></div>'
            : '<div class="empty-state"><strong>No recent requests</strong><span>No traffic events match the current filter.</span></div>';

        elements.analyticsSection.innerHTML =
            '<div class="section-heading">' +
            '<div><p class="eyebrow">ROUTE OBSERVABILITY</p><h1>Traffic analytics</h1>' +
            '<p class="muted">Per-route performance, errors, and recent requests for your organization.</p></div>' +
            '<div class="row-actions">' +
            '<select id="analyticsRangeSelect" class="status-select" aria-label="Time range">' + rangeOptionsHtml() + '</select>' +
            '<button id="refreshAnalyticsButton" class="button button-quiet" type="button">Refresh</button>' +
            '</div></div>' +
            '<div class="stats-grid">' +
            statCard("Total requests", summary.totalRequests, summary.successCount + " SUCCEEDED") +
            statCard("Error rate", summary.errorRatePercent + "%", summary.errorCount + " ERRORS", summary.errorCount > 0 ? "pending" : "active") +
            statCard("Rate limited", summary.rateLimitedCount, "HTTP 429 BLOCKED", summary.rateLimitedCount > 0 ? "suspended" : "") +
            statCard("Avg latency", summary.avgDurationMs + " ms", summary.idempotencyReplayedCount + " REPLAYS") +
            '</div>' +
            outcomeStripHtml(summary) +
            '<div class="table-card analytics-card-spaced">' +
            '<div class="panel-header"><h3>Route breakdown</h3></div>' +
            routeTableHtml + '</div>' +
            '<div class="table-card">' +
            '<div class="panel-header"><h3>Recent requests</h3>' +
            '<select id="analyticsRouteSelect" class="status-select" aria-label="Filter by route">' + routeOptions + '</select>' +
            '</div>' +
            eventTableHtml + '</div>';

        document.getElementById("analyticsRangeSelect").addEventListener("change", function(event) {
            state.analyticsRange = event.target.value;
            loadAnalytics().catch(handlePageError);
        });
        document.getElementById("analyticsRouteSelect").addEventListener("change", function(event) {
            state.analyticsRouteFilter = event.target.value;
            loadAnalytics().catch(handlePageError);
        });
        document.getElementById("refreshAnalyticsButton").addEventListener("click", function() {
            loadAnalytics().catch(handlePageError);
        });
    }

    async function api(path, options) {
        options = options || {};
        var method = options.method || "GET";
        var headers = { "Accept": "application/json" };
        if(options.body !== undefined) {
            headers["Content-Type"] = "application/json";
        }
        if(!options.publicRequest && state.token) {
            headers.Authorization = "Bearer " + state.token;
        }
        if(method !== "GET") {
            headers["X-Correlation-ID"] = correlationId();
        }

        var baseUrl = options.baseUrl || API_BASE_URL;
        var response = await fetch(baseUrl + path, {
            method: method,
            headers: headers,
            body: options.body === undefined ? undefined : JSON.stringify(options.body)
        });

        if(response.status === 401 && !options.publicRequest) {
            logout(false);
            throw new Error("Your session expired. Please sign in again.");
        }
        if(response.status === 404 && options.allow404) {
            return null;
        }

        var responseBody = null;
        var contentType = response.headers.get("content-type") || "";
        if(contentType.indexOf("application/json") >= 0) {
            responseBody = await response.json();
        }
        if(!response.ok) {
            var message = responseBody && responseBody.message ? responseBody.message : "Request failed with status " + response.status;
            if(responseBody && responseBody.errors) {
                var details = Object.keys(responseBody.errors).map(function(key) {
                    return key + ": " + responseBody.errors[key];
                }).join(" · ");
                if(details) {
                    message += " — " + details;
                }
            }
            throw new Error(message);
        }
        return responseBody;
    }

    function statusOptions(current) {
        return ["PENDING", "ACTIVE", "SUSPENDED"].map(function(status) {
            return '<option value="' + status + '"' + (status === current ? " selected" : "") + '>' + status + '</option>';
        }).join("");
    }

    function statCard(label, value, detail, tone) {
        var cls = tone ? "stat-card tone-" + tone : "stat-card";
        return '<article class="' + cls + '"><span>' + escapeHtml(label) + '</span><strong>' + value + '</strong><small>' + escapeHtml(detail) + '</small></article>';
    }

    function loadingBlock(message) {
        return '<div class="empty-state"><strong>Loading</strong><span>' + escapeHtml(message) + '</span></div>';
    }

    function setButtonLoading(button, loading, text) {
        if(!button) {
            return;
        }
        if(!button.dataset.originalHtml) {
            button.dataset.originalHtml = button.innerHTML;
        }
        button.disabled = loading;
        button.textContent = loading ? text : "";
        if(!loading) {
            button.innerHTML = button.dataset.originalHtml;
        }
    }

    function togglePassword() {
        var showing = elements.loginPassword.type === "text";
        elements.loginPassword.type = showing ? "password" : "text";
        elements.togglePassword.textContent = showing ? "Show" : "Hide";
    }

    function toggleMobileMenu() {
        document.querySelector(".sidebar").classList.toggle("open");
    }

    function defaultRoutePath() {
        if(state.organization && state.organization.slug) {
            return "/" + state.organization.slug + "/";
        }
        return "/";
    }

    function findById(list, id) {
        return list.find(function(item) { return String(item.id) === String(id); });
    }

    function countBy(list, property, value) {
        return list.filter(function(item) { return item[property] === value; }).length;
    }

    function initials(value) {
        return (value || "GW").split(/[-_.\s]+/).map(function(part) { return part.charAt(0); }).join("").slice(0, 2).toUpperCase();
    }

    function humanRole(role) {
        return role === "PLATFORM_ADMIN" ? "Platform admin" : "Tenant admin";
    }

    function formatDate(value) {
        if(!value) { return "—"; }
        return new Intl.DateTimeFormat(undefined, { year: "numeric", month: "short", day: "numeric" }).format(new Date(value));
    }

    function formatDateTime(value) {
        if(!value) { return "—"; }
        return new Intl.DateTimeFormat(undefined, {
            year: "numeric", month: "short", day: "numeric", hour: "2-digit", minute: "2-digit"
        }).format(new Date(value));
    }

    function prettyJson(value) {
        try {
            return JSON.stringify(JSON.parse(value), null, 2);
        }
        catch(error) {
            return value;
        }
    }

    function correlationId() {
        if(window.crypto && window.crypto.randomUUID) {
            return window.crypto.randomUUID();
        }
        return "ui-" + Date.now() + "-" + Math.random().toString(16).slice(2);
    }

    function toast(title, message, error) {
        var element = document.createElement("div");
        element.className = "toast" + (error ? " error" : "");
        var content = document.createElement("div");
        var strong = document.createElement("strong");
        var span = document.createElement("span");
        strong.textContent = title;
        span.textContent = message;
        content.appendChild(strong);
        content.appendChild(span);
        element.appendChild(content);
        elements.toastContainer.appendChild(element);
        setTimeout(function() { element.remove(); }, 4200);
    }

    function handlePageError(error) {
        toast("Could not load this page", error.message, true);
    }

    function escapeHtml(value) {
        return String(value === null || value === undefined ? "" : value)
            .replace(/&/g, "&amp;")
            .replace(/</g, "&lt;")
            .replace(/>/g, "&gt;")
            .replace(/"/g, "&quot;")
            .replace(/'/g, "&#039;");
    }

    function escapeAttribute(value) {
        return escapeHtml(value).replace(/`/g, "&#096;");
    }
})();