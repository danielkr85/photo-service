package com.narvalo.photoservice.security;

import com.narvalo.photoservice.exception.TooManyRequestsException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;

/**
 * Applies {@link AuthRequestRateLimiter} to {@code /api/v1/auth/**} (login, Google sign-in, refresh, logout). Over
 * the limit, the request is answered with 429 in the standard error format and never reaches the controller.
 * <p>
 * Deliberately not a Spring bean: {@code SecurityConfig} adds it to the security filter chain, and a bean would
 * also be registered a second time as a plain servlet filter.
 */
@RequiredArgsConstructor
public class AuthRateLimitFilter extends OncePerRequestFilter {

    static final String AUTH_PATH_PREFIX = "/api/v1/auth/";

    private final AuthRequestRateLimiter rateLimiter;
    private final HandlerExceptionResolver exceptionResolver;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(AUTH_PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            rateLimiter.acquire(request.getRemoteAddr());
        } catch (TooManyRequestsException ex) {
            exceptionResolver.resolveException(request, response, null, ex);
            return;
        }
        chain.doFilter(request, response);
    }
}
