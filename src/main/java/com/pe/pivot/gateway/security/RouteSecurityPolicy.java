package com.pe.pivot.gateway.security;

import java.util.List;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

/**
 * Security Policy encapsulating public URI whitelist and Role-Based Access Control (RBAC)
 * rules evaluated by the API Gateway (SRP).
 */
@Component
public class RouteSecurityPolicy {

  private static final String ROLE_ADMIN = "ROLE_ADMIN";
  private static final List<String> PUBLIC_PREFIXES = List.of(
          "/api/v1/auth/",
          "/actuator/",
          "/fallback/"
  );

  /**
   * Checks whether a request path is publicly accessible without a JWT token.
   *
   * @param path the incoming HTTP request path
   * @return true if the path does not require authentication
   */
  public boolean isPublicPath(String path) {
    return PUBLIC_PREFIXES.stream().anyMatch(path::startsWith);
  }

  /**
   * Checks whether the authenticated role is authorized to execute the HTTP method on the path.
   * Destructive/administrative endpoints (DELETE, /reactivate, /reverse) require ROLE_ADMIN.
   *
   * @param method the HTTP method
   * @param path the incoming request path
   * @param role the role claim extracted from the JWT
   * @return true if the role is allowed to proceed
   */
  public boolean isAuthorized(HttpMethod method, String path, String role) {
    if (ROLE_ADMIN.equalsIgnoreCase(role)) {
      return true;
    }
    boolean isAdminOnlyAction = method == HttpMethod.DELETE
            || path.endsWith("/reactivate")
            || path.endsWith("/reverse");
    return !isAdminOnlyAction;
  }
}