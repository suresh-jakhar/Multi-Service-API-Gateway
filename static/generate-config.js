const fs = require("fs");
const path = require("path");

const demoAccounts = [];

if (process.env.GATEKEEPER_DEMO_PLATFORM_USERNAME && process.env.GATEKEEPER_DEMO_PLATFORM_PASSWORD) {
    demoAccounts.push({
        label: process.env.GATEKEEPER_DEMO_PLATFORM_LABEL || "Platform Demo",
        username: process.env.GATEKEEPER_DEMO_PLATFORM_USERNAME,
        password: process.env.GATEKEEPER_DEMO_PLATFORM_PASSWORD
    });
}

if (process.env.GATEKEEPER_DEMO_TENANT_USERNAME && process.env.GATEKEEPER_DEMO_TENANT_PASSWORD) {
    demoAccounts.push({
        label: process.env.GATEKEEPER_DEMO_TENANT_LABEL || "Tenant Demo",
        username: process.env.GATEKEEPER_DEMO_TENANT_USERNAME,
        password: process.env.GATEKEEPER_DEMO_TENANT_PASSWORD
    });
}

const config = {
    apiBaseUrl: process.env.GATEKEEPER_API_BASE_URL || "http://localhost:8081",
    analyticsBaseUrl: process.env.GATEKEEPER_ANALYTICS_BASE_URL || "http://localhost:8082",
    gatewayBaseUrl: process.env.GATEKEEPER_GATEWAY_BASE_URL || "http://localhost:8080",
    demoAccounts
};

const outputPath = path.join(__dirname, "config.js");
fs.writeFileSync(outputPath, `window.GATEKEEPER_CONFIG = ${JSON.stringify(config, null, 2)};\n`, "utf8");
console.log(`Generated ${outputPath} with ${demoAccounts.length} demo account(s).`);
