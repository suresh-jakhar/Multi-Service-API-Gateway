const fs = require("fs");
const path = require("path");

const demoAccounts = [];

if (process.env.GATEKEEPER_DEMO_PLATFORM_USERNAME) {
    demoAccounts.push({
        label: process.env.GATEKEEPER_DEMO_PLATFORM_LABEL || "Platform Admin",
        username: process.env.GATEKEEPER_DEMO_PLATFORM_USERNAME
    });
}

if (process.env.GATEKEEPER_DEMO_TENANT_USERNAME) {
    demoAccounts.push({
        label: process.env.GATEKEEPER_DEMO_TENANT_LABEL || "Tenant Demo",
        username: process.env.GATEKEEPER_DEMO_TENANT_USERNAME
    });
}

const config = {
    apiBaseUrl: process.env.GATEKEEPER_API_BASE_URL || "http://localhost:8081",
    analyticsBaseUrl: process.env.GATEKEEPER_ANALYTICS_BASE_URL || "http://localhost:8082",
    gatewayBaseUrl: process.env.GATEKEEPER_GATEWAY_BASE_URL || "http://localhost:8080",
    contactEmail: process.env.GATEKEEPER_DEMO_CONTACT_EMAIL || "gettingsuresh@gmail.com",
    demoAccounts
};

const outputPath = path.join(__dirname, "config.js");
fs.writeFileSync(outputPath, `window.GATEKEEPER_CONFIG = ${JSON.stringify(config, null, 2)};\n`, "utf8");
console.log(`Generated ${outputPath} with ${demoAccounts.length} demo account(s) (no passwords exposed).`);
