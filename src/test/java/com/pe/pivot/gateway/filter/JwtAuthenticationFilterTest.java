package com.pe.pivot.gateway.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pe.pivot.gateway.security.RouteSecurityPolicy;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Unit test suite for JwtAuthenticationFilter.
 */
class JwtAuthenticationFilterTest {

  private static final String SECRET =
          "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
  private static final String HEADER_AUTH_USER = "X-Auth-User";
  private static final String HEADER_AUTH_ROLE = "X-Auth-Role";
  private static final String HEADER_AUTH_CUSTOMER = "X-Auth-Customer-Id";

  private RouteSecurityPolicy policy;
  private SecretKey signingKey;
  private GatewayFilterChain chain;
  private JwtAuthenticationFilter filter;

  @BeforeEach
  void setUp() {
    policy = new RouteSecurityPolicy();
    signingKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET));
    chain = mock(GatewayFilterChain.class);
    when(chain.filter(any(ServerWebExchange.class))).thenReturn(Mono.empty());
    filter = new JwtAuthenticationFilter(policy, SECRET, true);
  }

  @Test
  @DisplayName("Should be forward a valid JWT and propagate the identity headers (happy path)")
  void shouldBeForwardValidJwtAndPropagateHeaders() {
    // Arrange
    String token = token("john", "ROLE_USER", "customer-1",
            Instant.now().plusSeconds(300));
    MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/customers", token);
    ArgumentCaptor<ServerWebExchange> captor =
            ArgumentCaptor.forClass(ServerWebExchange.class);

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    verify(chain).filter(captor.capture());
    HttpHeaders headers = captor.getValue().getRequest().getHeaders();
    assertEquals("john", headers.getFirst(HEADER_AUTH_USER));
    assertEquals("ROLE_USER", headers.getFirst(HEADER_AUTH_ROLE));
    assertEquals("customer-1", headers.getFirst(HEADER_AUTH_CUSTOMER));
  }

  @Test
  @DisplayName("Should be skip the validation when JWT security is disabled")
  void shouldBeSkipValidationWhenJwtIsDisabled() {
    // Arrange
    JwtAuthenticationFilter disabledFilter =
            new JwtAuthenticationFilter(policy, SECRET, false);
    MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/customers", null);

    // Act
    StepVerifier.create(disabledFilter.filter(exchange, chain)).verifyComplete();

    // Assert
    verify(chain).filter(any(ServerWebExchange.class));
    assertNull(exchange.getResponse().getStatusCode());
  }

  @Test
  @DisplayName("Should be allow a public path without any token")
  void shouldBeAllowPublicPathWithoutToken() {
    // Arrange
    MockServerWebExchange exchange = exchange(HttpMethod.POST, "/api/v1/auth/login", null);

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    verify(chain).filter(any(ServerWebExchange.class));
    assertNull(exchange.getResponse().getStatusCode());
  }

  @Test
  @DisplayName("Should be reject a request without the Authorization header")
  void shouldBeRejectMissingAuthorizationHeader() {
    // Arrange
    MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/customers", null);

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    assertTrue(body(exchange).contains("Missing or malformed Authorization Bearer token."));
    verify(chain, never()).filter(any(ServerWebExchange.class));
  }

  @Test
  @DisplayName("Should be reject a malformed Authorization header")
  void shouldBeRejectMalformedAuthorizationHeader() {
    // Arrange
    MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/customers", null,
            "Basic dXNlcjpwYXNz");

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    assertTrue(body(exchange).contains("Missing or malformed Authorization Bearer token."));
  }

  @Test
  @DisplayName("Should be reject a token that cannot be parsed")
  void shouldBeRejectInvalidToken() {
    // Arrange
    MockServerWebExchange exchange =
            exchange(HttpMethod.GET, "/api/v1/customers", "not-a-real-jwt");

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    assertTrue(body(exchange).contains("Invalid or expired JWT token."));
  }

  @Test
  @DisplayName("Should be reject an expired token")
  void shouldBeRejectExpiredToken() {
    // Arrange
    String token = token("john", "ROLE_USER", "customer-1",
            Instant.now().minusSeconds(60));
    MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/customers", token);

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    assertTrue(body(exchange).contains("Invalid or expired JWT token."));
  }

  @Test
  @DisplayName("Should be forbid a regular user from deleting a resource")
  void shouldBeForbidUserDelete() {
    // Arrange
    String token = token("john", "ROLE_USER", "customer-1",
            Instant.now().plusSeconds(300));
    MockServerWebExchange exchange =
            exchange(HttpMethod.DELETE, "/api/v1/customers/1", token);

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
    assertTrue(body(exchange).contains("Insufficient permissions"));
    verify(chain, never()).filter(any(ServerWebExchange.class));
  }

  @Test
  @DisplayName("Should be forbid a regular user from reactivating a customer")
  void shouldBeForbidUserReactivate() {
    // Arrange
    String token = token("john", "ROLE_USER", "customer-1",
            Instant.now().plusSeconds(300));
    MockServerWebExchange exchange = exchange(HttpMethod.POST,
            "/api/v1/customers/1/reactivate", token);

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
  }

  @Test
  @DisplayName("Should be forbid a regular user from reversing a transaction")
  void shouldBeForbidUserReverse() {
    // Arrange
    String token = token("john", "ROLE_USER", "customer-1",
            Instant.now().plusSeconds(300));
    MockServerWebExchange exchange = exchange(HttpMethod.POST,
            "/api/v1/transactions/1/reverse", token);

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
  }

  @Test
  @DisplayName("Should be allow an admin to delete a resource")
  void shouldBeAllowAdminDelete() {
    // Arrange
    String token = token("admin", "ROLE_ADMIN", "customer-9",
            Instant.now().plusSeconds(300));
    MockServerWebExchange exchange =
            exchange(HttpMethod.DELETE, "/api/v1/customers/1", token);
    ArgumentCaptor<ServerWebExchange> captor =
            ArgumentCaptor.forClass(ServerWebExchange.class);

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    verify(chain).filter(captor.capture());
    assertEquals("ROLE_ADMIN",
            captor.getValue().getRequest().getHeaders().getFirst(HEADER_AUTH_ROLE));
    assertEquals("admin",
            captor.getValue().getRequest().getHeaders().getFirst(HEADER_AUTH_USER));
  }

  @Test
  @DisplayName("Should be propagate empty headers when optional claims are absent")
  void shouldBePropagateEmptyHeadersWhenClaimsAreAbsent() {
    // Arrange
    String token = token("john", null, null, Instant.now().plusSeconds(300));
    MockServerWebExchange exchange = exchange(HttpMethod.GET, "/api/v1/customers", token);
    ArgumentCaptor<ServerWebExchange> captor =
            ArgumentCaptor.forClass(ServerWebExchange.class);

    // Act
    StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

    // Assert
    verify(chain).filter(captor.capture());
    HttpHeaders headers = captor.getValue().getRequest().getHeaders();
    assertEquals("", headers.getFirst(HEADER_AUTH_ROLE));
    assertEquals("", headers.getFirst(HEADER_AUTH_CUSTOMER));
  }

  @Test
  @DisplayName("Should be expose a filter order of minus fifty")
  void shouldBeExposeFilterOrder() {
    // Act & Assert
    assertEquals(-50, filter.getOrder());
  }

  private MockServerWebExchange exchange(
          HttpMethod method, String path, String token) {
    return exchange(method, path, token, null);
  }

  private MockServerWebExchange exchange(
          HttpMethod method, String path, String token, String rawHeader) {
    MockServerHttpRequest.BodyBuilder builder =
            MockServerHttpRequest.method(method, path);
    if (token != null) {
      builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }
    if (rawHeader != null) {
      builder.header(HttpHeaders.AUTHORIZATION, rawHeader);
    }
    return MockServerWebExchange.from(builder.build());
  }

  private String token(
          String subject, String role, String customerId, Instant expiration) {
    JwtBuilder builder = Jwts.builder()
            .subject(subject)
            .issuedAt(Date.from(Instant.now()))
            .expiration(Date.from(expiration))
            .signWith(signingKey);
    if (role != null) {
      builder.claim("role", role);
    }
    if (customerId != null) {
      builder.claim("customerId", customerId);
    }
    return builder.compact();
  }

  private String body(MockServerWebExchange exchange) {
    String body = exchange.getResponse().getBodyAsString().block();
    assertNotNull(body);
    return body;
  }
}
