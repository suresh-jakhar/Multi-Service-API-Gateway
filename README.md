# Multi-Service API Gateway

A multi-tenant, event-driven API gateway built with **Java 21**, **Spring Boot 4.2**, **MySQL**, **Redis**, **Apache Kafka**, and **MongoDB**.

It separates the **control plane** (tenants, routes, versioning, RBAC, auditing) from the **data plane** (reverse proxying, rate limiting, idempotency, header rules, CORS) and streams traffic events asynchronously to an **analytics service**.

---

## Live Deployment

| Component | URL | Hosting |
| --- | --- | --- |
| **Control Plane UI** (`static/`) | https://multi-service-api-gateway-static.vercel.app | Vercel |
| **API Management Service** | https://api-management-service-gkfo.onrender.com/health | Render |
| **Smart Gateway Service** | https://multi-service-api-gateway.onrender.com/health | Render |
| **Analytics Service** | https://analytics-service-w2xw.onrender.com/health | Render |

**Infrastructure:** TiDB MySQL · Upstash Redis · Aiven Apache Kafka · MongoDB Atlas

> **Note:** Render services may cold-start after inactivity (~50–90s on the first request; normal latency afterwards).
>
> **Demo Access:** Reach out at **[gettingsuresh@gmail.com](mailto:gettingsuresh@gmail.com)** for demo credentials.

---

## Architecture

### System Overview

```mermaid
flowchart LR
    PA["Platform Admin<br/>(Dashboard)"]
    TA["Tenant Admin<br/>(Dashboard)"]
    Client["Client / Browser Apps"]

    subgraph CP["Control Plane"]
        MGMT["api-management-service<br/>(:8081)"]
        MYSQL[("MySQL / TiDB<br/>Orgs, Users, Routes,<br/>Versions, Audit Records")]
    end

    subgraph DP["Data Plane"]
        GW["smart-gateway-service<br/>(:8080)"]
        REDIS[("Redis / Upstash<br/>Rate Limits & Idempotency")]
        UPSTREAM["Upstream Services"]
    end

    subgraph BUS["Kafka Event Bus"]
        KCFG["gateway-configuration-events<br/>(broadcast)"]
        KTRF["gateway-traffic-events<br/>(work-queue)"]
    end

    subgraph AN["Analytics"]
        ANA["analytics-service<br/>(:8082)"]
        MONGO[("MongoDB / Atlas<br/>traffic_events")]
    end

    PA -- "JWT (PLATFORM_ADMIN)" --> MGMT
    PA -- "JWT (PLATFORM_ADMIN)" --> ANA
    TA -- "JWT (TENANT_ADMIN)" --> MGMT
    TA -- "JWT (TENANT_ADMIN)" --> ANA

    MGMT --> MYSQL
    MGMT -- "config changed" --> KCFG
    KCFG -- "reload routes" --> GW
    GW -- "startup sync (GATEWAY_SERVICE JWT)" --> MGMT

    Client -- "HTTPS (no JWT)" --> GW
    GW -- "rate limit & idempotency" --> REDIS
    GW -- "HTTP/1.1 forward" --> UPSTREAM
    GW -- "async traffic event" --> KTRF
    KTRF --> ANA
    ANA --> MONGO
```

### Access Matrix

| Actor | Auth | Allowed | Blocked |
| --- | --- | --- | --- |
| **Platform Admin** (`PLATFORM_ADMIN`) | HS256 JWT | Manage organizations (`PENDING` / `ACTIVE` / `SUSPENDED` / soft-delete) & tenant admins; view global analytics | `/api/tenant/**`, `/api/gateway/routes` |
| **Tenant Admin** (`TENANT_ADMIN`) | HS256 JWT (`organizationId`) | Manage own org name, routes, policies, header rules; view own versions, audits, and analytics | Other tenants' resources, `/api/platform/**`, `/api/analytics/platform/**` |
| **Gateway Service** (`GATEWAY_SERVICE`) | HS256 JWT | `GET /api/gateway/routes` on startup and after Kafka config events | Any mutation or analytics endpoint |
| **Client / Browser** | Public | Call any active gateway route (e.g. `/quickcart/orders/1`, `/quickcart/catalog/1`) | Control-plane & analytics APIs |

### Request Flows

#### 1. Control-Plane & Live Config Sync

```mermaid
sequenceDiagram
    actor Admin as Platform / Tenant Admin
    participant MGMT as api-management-service
    participant DB as MySQL / TiDB
    participant KCFG as Kafka (config events)
    participant GW as smart-gateway-service

    Admin->>MGMT: POST /api/tenant/routes (Bearer JWT)
    MGMT->>MGMT: Validate role, org scope, path pattern & target URL
    MGMT->>DB: Save route + version snapshot + @Audited log
    MGMT->>KCFG: Publish GATEWAY_CONFIGURATION_CHANGED
    MGMT-->>Admin: 201 Created (route JSON + X-Correlation-ID)
    KCFG-->>GW: Broadcast to every gateway instance
    GW->>MGMT: GET /api/gateway/routes (GATEWAY_SERVICE JWT)
    MGMT-->>GW: 200 OK (active routes)
    GW->>GW: Atomically swap RouteRegistry (no restart)
```

#### 2. Client Traffic Pipeline

```mermaid
sequenceDiagram
    actor Client as Client / Browser
    participant GW as smart-gateway-service
    participant Redis as Redis / Upstash
    participant Up as Upstream Service
    participant KTRF as Kafka (traffic events)
    participant ANA as analytics-service
    participant Mongo as MongoDB / Atlas

    Client->>GW: GET or POST /org/route/... (optional X-Correlation-ID)
    GW->>GW: CorrelationIdFilter + CORS preflight
    GW->>GW: Match route & method (404 / 405 on miss)
    GW->>Redis: Lua INCR + EXPIRE + TTL (per org:route:clientIp)
    alt Over limit
        Redis-->>GW: allowed = false, retryAfter
        GW-->>Client: 429 Too Many Requests + Retry-After
    else Within limit
        GW->>Redis: POST + idempotencyEnabled claim key (400 / 409 / replay)
        GW->>Up: Apply REQUEST header rules & forward via HTTP/1.1
        Up-->>GW: Status, headers & body (or 502 / 504 on failure)
        GW->>Redis: Cache response (24h) or release lock on 5xx/error
        GW-->>Client: Response + RESPONSE rules + X-RateLimit + X-Correlation-ID
    end
    GW-->>KTRF: finally publish GatewayTrafficEvent
    KTRF-->>ANA: Consume event (shared group)
    ANA->>Mongo: Insert into traffic_events
```

---

## Implementation Highlights

- **AOP auditing:** custom `@Audited` annotation with an `@Order(100)` `@Aspect` running outside `@Transactional`, so `FAILED` mutations persist in `control_plane_audit_records` even on rollback.
- **Route safety & versioning:** Flyway schema + `PathPatternParser` syntax checks + target URL validation (blocks link-local/metadata/multicast targets) + immutable JSON snapshots per edit.
- **Dual Kafka consumer strategy:** unique consumer group per gateway replica for live config broadcasts (`latest`), and a shared consumer group in `analytics-service` (`earliest`) so events buffer safely if analytics is down.
- **Atomic Redis policies:** Lua `INCR`/`EXPIRE`/`TTL` rate limiting keyed by `CF-Connecting-IP` → `True-Client-IP` → `X-Forwarded-For` → remote address; `POST` idempotency with 30s `IN_PROGRESS` lock, 24h Base64 replay, and automatic lock release on `5xx`.
- **Protocol & CORS hygiene:** strips hop-by-hop headers, HTTP/2 pseudo-headers, and duplicate upstream `Access-Control-*` headers; handles `OPTIONS` preflights centrally and propagates `X-Correlation-ID` across responses, MDC, audits, and Kafka.
- **Security-conscious UI:** build-time `static/generate-config.js` injects service URLs and username-only demo chips (no passwords shipped in frontend JS).

---

## Tech Stack

| Layer | Technologies |
| --- | --- |
| Backend | Java 21, Spring Boot 4.2.1, Spring Security (HS256 JWT), Spring Data JPA / Redis / MongoDB, Spring Kafka, Spring AOP, Lombok |
| Data & Messaging | MySQL 8 / TiDB, Flyway, Redis / Upstash, Apache Kafka / Aiven, MongoDB / Atlas |
| Frontend | HTML, CSS, Vanilla JS (zero build step) |
| Deployment | Multi-stage Dockerfiles, Render, Vercel |

---

## Repository Structure

```text
Multi-Service-API-Gateway/
├── api-management-service/   # Control plane (:8081)
├── smart-gateway-service/    # Data plane (:8080)
├── analytics-service/        # Analytics service (:8082)
└── static/                   # Control plane UI (Vercel)
```

---

## API Endpoints

### `api-management-service` (`:8081`)
| Method | Path | Access |
| --- | --- | --- |
| `GET` | `/health` | Public |
| `POST` | `/api/auth/login` | Public |
| `GET` | `/api/gateway/routes` | `GATEWAY_SERVICE` |
| `POST/GET` | `/api/platform/organizations` | `PLATFORM_ADMIN` |
| `GET/PUT/DELETE` | `/api/platform/organizations/{id}` | `PLATFORM_ADMIN` |
| `PATCH` | `/api/platform/organizations/{id}/status` | `PLATFORM_ADMIN` |
| `POST/GET/PUT/DELETE` | `/api/platform/organizations/{organizationId}/tenant-admin` | `PLATFORM_ADMIN` |
| `GET/PUT` | `/api/tenant/organization` | `TENANT_ADMIN` |
| `POST/GET` | `/api/tenant/routes` | `TENANT_ADMIN` |
| `GET/PUT/DELETE` | `/api/tenant/routes/{id}` | `TENANT_ADMIN` |
| `PATCH` | `/api/tenant/routes/{id}/status` | `TENANT_ADMIN` |
| `GET` | `/api/tenant/route-versions/{routeId}` | `TENANT_ADMIN` |
| `GET` | `/api/tenant/audit-records` | `TENANT_ADMIN` |

### `analytics-service` (`:8082`)
| Method | Path | Access |
| --- | --- | --- |
| `GET` | `/health` | Public |
| `GET` | `/api/analytics/summary` | `TENANT_ADMIN` |
| `GET` | `/api/analytics/routes` | `TENANT_ADMIN` |
| `GET` | `/api/analytics/events` | `TENANT_ADMIN` |
| `GET` | `/api/analytics/platform/summary` | `PLATFORM_ADMIN` |
| `GET` | `/api/analytics/platform/organizations` | `PLATFORM_ADMIN` |

### `smart-gateway-service` (`:8080`)
- `GET /health` — Public health check
- `* /**` — Proxies traffic matching active tenant routes

---

Built by **Suresh Jakhar** · [gettingsuresh@gmail.com](mailto:gettingsuresh@gmail.com)
