package com.pe.pivot.gateway.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/**
 * Unit test suite for RouteSecurityPolicy.
 */
class RouteSecurityPolicyTest {

  private RouteSecurityPolicy policy;

  @BeforeEach
  void setUp() {
    policy = new RouteSecurityPolicy();
  }

  @Test
  @DisplayName("Should be allow documented public paths without authentication (happy path)")
  void shouldBeAllowPublicPaths() {
    // Act & Assert
    assertTrue(policy.isPublicPath("/api/v1/auth/login"));
    assertTrue(policy.isPublicPath("/api/v1/auth/register"));
    assertTrue(policy.isPublicPath("/actuator/health"));
    assertTrue(policy.isPublicPath("/fallback/ms-account"));
    assertFalse(policy.isPublicPath("/api/v1/customers"));
    assertFalse(policy.isPublicPath("/api/v1/yanki/wallets"));
  }

  @Test
  @DisplayName("Should be authorize an admin for every HTTP method")
  void shouldBeAuthorizeAdminForEveryMethod() {
    // Act & Assert
    assertTrue(policy.isAuthorized(HttpMethod.DELETE, "/api/v1/customers/1", "ROLE_ADMIN"));
    assertTrue(policy.isAuthorized(HttpMethod.POST, "/api/v1/customers/1/reactivate",
            "ROLE_ADMIN"));
    assertTrue(policy.isAuthorized(HttpMethod.POST, "/api/v1/payments/1/reverse",
            "ROLE_ADMIN"));
    assertTrue(policy.isAuthorized(HttpMethod.GET, "/api/v1/customers", "ROLE_ADMIN"));
  }

  @Test
  @DisplayName("Should be treat the admin role as case insensitive")
  void shouldBeTreatAdminRoleAsCaseInsensitive() {
    // Act & Assert
    assertTrue(policy.isAuthorized(HttpMethod.DELETE, "/api/v1/customers/1", "role_admin"));
  }

  @Test
  @DisplayName("Should be allow a regular user to perform read operations")
  void shouldBeAllowUserReadOperations() {
    // Act & Assert
    assertTrue(policy.isAuthorized(HttpMethod.GET, "/api/v1/customers", "ROLE_USER"));
    assertTrue(policy.isAuthorized(HttpMethod.POST, "/api/v1/payments", "ROLE_USER"));
    assertTrue(policy.isAuthorized(HttpMethod.PUT, "/api/v1/customers/1", "ROLE_USER"));
  }

  @Test
  @DisplayName("Should be forbid a regular user from deleting resources")
  void shouldBeForbidUserDelete() {
    // Act & Assert
    assertFalse(policy.isAuthorized(HttpMethod.DELETE, "/api/v1/customers/1", "ROLE_USER"));
  }

  @Test
  @DisplayName("Should be forbid a regular user from reactivating resources")
  void shouldBeForbidUserReactivate() {
    // Act & Assert
    assertFalse(policy.isAuthorized(HttpMethod.POST,
            "/api/v1/customers/1/reactivate", "ROLE_USER"));
  }

  @Test
  @DisplayName("Should be forbid a regular user from reversing transactions")
  void shouldBeForbidUserReverse() {
    // Act & Assert
    assertFalse(policy.isAuthorized(HttpMethod.POST,
            "/api/v1/transactions/1/reverse", "ROLE_USER"));
  }

  @Test
  @DisplayName("Should be forbid an absent role from administrative operations")
  void shouldBeForbidAbsentRoleOnDelete() {
    // Act & Assert
    assertFalse(policy.isAuthorized(HttpMethod.DELETE, "/api/v1/customers/1", null));
    assertTrue(policy.isAuthorized(HttpMethod.GET, "/api/v1/customers", null));
  }
}
