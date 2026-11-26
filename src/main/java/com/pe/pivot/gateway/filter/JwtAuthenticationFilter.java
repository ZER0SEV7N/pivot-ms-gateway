package com.pe.pivot.gateway.filter;

import com.pe.pivot.gateway.security.RouteSecurityPolicy;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import javax.crypto.SecretKey;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Reactive GlobalFilter validating HS256 JWT tokens and enforcing RBAC at the API Gateway.
 */
@Slf4j
@Component
public class JwtAuthenticationFilter implements GlobalFilter, Ordered {

  // Constants for JWT processing, claim names, and custom headers
  private static final String BEARER_PREFIX = "Bearer ";
  private static final String CLAIM_ROLE = "role";
  private static final String CLAIM_CUSTOMER_ID = "customerId";
  private static final String HEADER_AUTH_USER = "X-Auth-User";
  private static final String HEADER_AUTH_ROLE = "X-Auth-Role";
  private static final String HEADER_AUTH_CUSTOMER = "X-Auth-Customer-Id";

  // The filter checks for a valid JWT in the Authorization header on protected routes.
  private final RouteSecurityPolicy securityPolicy;
  private final SecretKey signingKey;
  private final boolean jwtEnabled;

  /**
   * Constructor for JwtAuthenticationFilter.
   *
   * @param securityPolicy - policy resolving public routes and role permissions
   * @param secretKey - secret key used for signing and verifying JWT tokens
   * @param jwtEnabled - flag indicating whether JWT validation is enabled
   */
  public JwtAuthenticationFilter(
          RouteSecurityPolicy securityPolicy,
          @Value("${application.security.jwt.secret-key}") String secretKey,
          @Value("${application.security.jwt.enabled:true}") boolean jwtEnabled) {
    this.securityPolicy = securityPolicy;
    this.signingKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secretKey));
    this.jwtEnabled = jwtEnabled;
  }

  /**
   * Filters incoming requests to validate JWT tokens and enforce RBAC.
   *
   * @param exchange the current server exchange
   * @param chain provides a way to delegate to the next filter
   * @return - a Mono that indicates when request processing is complete
   */
  @Override
  public @NonNull Mono<Void> filter(
          @NonNull ServerWebExchange exchange,
          @NonNull GatewayFilterChain chain) {
    String path = exchange.getRequest().getURI().getPath();
    if (!jwtEnabled || securityPolicy.isPublicPath(path)) {
      return chain.filter(exchange);
    }

    // Extract the Authorization header and validate the JWT token
    String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
    if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
      return writeError(exchange, HttpStatus.UNAUTHORIZED,
              "Missing or malformed Authorization Bearer token.");
    }

    // Extract the JWT token from the Authorization header and parse it to retrieve claims
    String token = authHeader.substring(BEARER_PREFIX.length()).trim();
    Claims claims;
    try {
      claims = Jwts.parser()
              .verifyWith(signingKey)
              .build()
              .parseSignedClaims(token)
              .getPayload();
    } catch (JwtException | IllegalArgumentException ex) {
      log.warn("Rejected invalid JWT on path {}: {}", path, ex.getMessage());
      return writeError(exchange, HttpStatus.UNAUTHORIZED, "Invalid or expired JWT token.");
    }

    // Extract the user's role and check authorization for the requested path.
    String role = claims.get(CLAIM_ROLE, String.class);
    if (!securityPolicy.isAuthorized(exchange.getRequest().getMethod(), path, role)) {
      log.warn("Forbidden access for user {} with role {} on {} {}",
              claims.getSubject(), role, exchange.getRequest().getMethod(), path);
      return writeError(exchange, HttpStatus.FORBIDDEN,
              "Insufficient permissions (ROLE_ADMIN required for this operation).");
    }

    // Mutate the request to include user information in custom headers for downstream services
    ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
            .header(HEADER_AUTH_USER, claims.getSubject())
            .header(HEADER_AUTH_ROLE, role != null ? role : "")
            .header(HEADER_AUTH_CUSTOMER,
                    claims.get(CLAIM_CUSTOMER_ID, String.class) != null
                            ? claims.get(CLAIM_CUSTOMER_ID, String.class) : "")
            .build();

    return chain.filter(exchange.mutate().request(mutatedRequest).build());
  }

  /**
   * Returns the order of this filter in the filter chain. A lower value means higher precedence.
   *
   * @return - the order value of this filter
   */
  @Override
  public int getOrder() {
    return -50;
  }

  /**
   * Writes a standardized JSON error response when validation fails or access is denied.
   *
   * @param exchange - the current server exchange
   * @param status - the HTTP status to return (e.g., 401 Unauthorized, 403 Forbidden)
   * @param message - the error message to include in the response body
   * @return - a Mono that completes when the response is written
   */
  private Mono<Void> writeError(ServerWebExchange exchange, HttpStatus status, String message) {
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(status);
    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

    // Construct a JSON error response body with timestamp, status, error, message, and path
    String body = String.format(
            "{\"timestamp\":\"%s\",\"status\":%d,\"error\":\"%s\","
                    + "\"message\":\"%s\",\"path\":\"%s\"}",
            Instant.now(), status.value(), status.getReasonPhrase(), message,
            exchange.getRequest().getURI().getPath());

    // Write the JSON error response to the response body using a DataBuffer
    DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
    return response.writeWith(Mono.just(buffer));
  }
}