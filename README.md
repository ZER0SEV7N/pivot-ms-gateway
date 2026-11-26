# Pivot Banking System - API Gateway Microservice (`pivot-ms-gateway`)

## Overview
Reactive edge API Gateway (`:8080`) acting as the single entry point for the **Pivot Banking System** (Phases I, II, and III). Built on **Spring Cloud Gateway 5.0.4 (WebFlux / Netty)**, it provides dynamic Eureka load-balanced routing (`lb://<service>`), **stateless HS256 JWT authentication and Role-Based Access Control (RBAC)** (Phase III), distributed **`X-Correlation-Id` tracing**, and **Resilience4j Circuit Breakers (2-second timeout)** with structured JSON fallbacks across all 6 backend microservices.

## Architecture, Design Patterns & Quality Gates
- **Architectural Style:** Reactive Edge Gateway with clear separation between security policy, global WebFlux filters, and fallback handlers.
- **Reactive Stack:** Java 17 + Spring Boot `4.1.2` + Spring Cloud `2025.1.4` + **Spring Cloud Gateway Server WebFlux (`5.0.4`)** + Netflix Eureka Client + **Resilience4j** + **HashiCorp Vault** + **JJWT (`0.12.6`)** + Spring Boot Actuator.
- **SOLID & Key Components:**
  - **Security Policy Separation (`RouteSecurityPolicy`):** Isolates public route allowlists (`/api/v1/auth/**`, `/actuator/**`, `/fallback/**`) and admin-only RBAC rules (`DELETE`, `/reactivate`, `/reverse`) from HTTP filter plumbing.
  - **JWT Edge Filter (`JwtAuthenticationFilter` - `GlobalFilter`):** Verifies the HS256 signature using the shared Vault secret, rejects missing/invalid tokens with `401 Unauthorized` and insufficient roles with `403 Forbidden`, and forwards `X-Auth-User`, `X-Auth-Role`, and `X-Auth-Customer-Id` headers downstream.
  - **Distributed Tracing (`CorrelationIdFilter`):** Guarantees an `X-Correlation-Id` header on every incoming request and response for end-to-end Loki/Grafana log correlation.
  - **Graceful Degradation (`GatewayFallbackController`):** Returns standardized JSON `503 Service Unavailable` responses (`FallbackResponse`) whenever a downstream Circuit Breaker opens or exceeds the 2-second timeout.
- **Code Quality & Testing:**
  - **Google Java Style (`maven-checkstyle-plugin`):** Enforced during Maven `validate` phase.
  - **Unit Testing (`JUnit 5` + `Mockito` + `Reactor StepVerifier`):** Achieving **100% instruction coverage (391/391) and 100% branch coverage (26/26)** verified by **JaCoCo (`0.8.15`)** (minimum gate: 90%).

## Security & Secrets (`HashiCorp Vault`)
- **Vault Path:** `secret/pivot-bank` (`optional:vault://` with Config Server fallback).
- **Required Secret Key:** `jwt-secret-key` (shared Base64 HS256 signing key with `ms-auth`).
- **RBAC Enforcement Matrix:**
  - **Public (No JWT required):** `/api/v1/auth/**`, `/actuator/**`, `/fallback/**`.
  - **Authenticated (`ROLE_USER` or `ROLE_ADMIN`):** Standard `GET`, `POST`, `PUT`, `PATCH` endpoints across `/api/v1/{customers,accounts,debit-cards,credits,transactions,yanki}/**`.
  - **Admin Only (`ROLE_ADMIN`):** Any `DELETE` request, `/reactivate`, and `/reverse` operations.

## Routed Services & Circuit Breakers (`spring.cloud.gateway.server.webflux.*`)

| Route ID | Path Predicate | Target Service | Circuit Breaker & Fallback |
| :--- | :--- | :--- | :--- |
| `ms-auth-route` | `/api/v1/auth/**` | `lb://ms-auth` | `authServiceCircuitBreaker` -> `/fallback/ms-auth` |
| `ms-customer-route` | `/api/v1/customers/**` | `lb://ms-customer` | `customerServiceCircuitBreaker` -> `/fallback/ms-customer` |
| `ms-account-route` | `/api/v1/accounts/**`, `/api/v1/debit-cards/**` | `lb://ms-account` | `accountServiceCircuitBreaker` -> `/fallback/ms-account` |
| `ms-credit-route` | `/api/v1/credits/**` | `lb://ms-credit` | `creditServiceCircuitBreaker` -> `/fallback/ms-credit` |
| `ms-transaction-route` | `/api/v1/transactions/**` | `lb://ms-transaction` | `transactionServiceCircuitBreaker` -> `/fallback/ms-transaction` |
| `ms-yanki-route` | `/api/v1/yanki/**` | `lb://ms-yanki` | `yankiServiceCircuitBreaker` -> `/fallback/ms-yanki` |

**Resilience4j Defaults:** `slidingWindowSize: 10`, `minimumNumberOfCalls: 5`, `failureRateThreshold: 50%`, `waitDurationInOpenState: 10s`, `timeoutDuration: 2s`.

## Inter-Service Communication & Observability
- **`pivot-ms-config` (`:8888`):** Loads centralized route definitions, JWT toggle/key, and Resilience4j thresholds (`ms-gateway.yml`).
- **`pivot-ms-eureka` (`:8761`):** Registers as `MS-GATEWAY` and resolves `lb://` backend service instances dynamically.
- **Observability:** Exposes `/actuator/health/liveness` & `/actuator/health/readiness` and ships structured logs with `X-Correlation-Id` via **Promtail -> Loki -> Grafana (`:3000`)**.

## How to Run (Local, Docker & Kubernetes)
1. Ensure `ms-config` (`:8888`), `ms-eureka` (`:8761`), HashiCorp Vault (`:8200`), and the target domain microservices are running.
2. Run unit tests, Checkstyle validation, and verify the 90% JaCoCo coverage gate:
   ```powershell
   mvn clean verify
   ```
3. Start the gateway locally (port `8080`):
   ```powershell
   mvn spring-boot:run
   ```
4. Build and run as a Docker container (or deploy via `ENVIROMENT/k8s/06-gateway.yaml` in namespace `pivot-banking`):
   ```powershell
   docker build -t pivot/ms-gateway:1.0.0 .
   docker run -d -p 8080:8080 --name pivot-ms-gateway pivot/ms-gateway:1.0.0
   ```
