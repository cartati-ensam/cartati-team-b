package com.cartati.switching.clearing.web;

import static java.nio.charset.StandardCharsets.UTF_8;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Protège /api/clearing/** : "Authorization: Bearer <CLEARING_ACCESS_TOKEN>" (contrat
 * switch-service.provides-to.issuer-service.yaml), comparé en temps constant. Le secret n'est jamais journalisé.
 * Jeton non configuré = tout est refusé (503) : on échoue fermé, jamais ouvert.
 * Le jeton est lu avec @Value (et non via ClearingProperties) pour que les tests @WebMvcTest démarrent.
 */
@Component
public class ClearingAccessFilter extends OncePerRequestFilter {

    private static final String SCHEME = "Bearer ";

    private final byte[] expected;

    public ClearingAccessFilter(@Value("${cartati.clearing.access-token:}") String token) {
        this.expected = (token == null || token.isBlank()) ? null : token.getBytes(UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/clearing/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
        throws ServletException, IOException {
        if (expected == null) {
            reject(res, 503, "SERVICE_UNAVAILABLE", "Service indisponible", "clearing access is not configured");
            return;
        }
        String header = req.getHeader("Authorization");
        String given = (header != null && header.regionMatches(true, 0, SCHEME, 0, SCHEME.length()))
            ? header.substring(SCHEME.length()).trim() : "";
        if (given.isEmpty() || !MessageDigest.isEqual(expected, given.getBytes(UTF_8))) {
            res.setHeader("WWW-Authenticate", "Bearer");
            reject(res, 401, "UNAUTHENTICATED", "Non authentifié", "missing or invalid bearer token");
            return;
        }
        chain.doFilter(req, res);
    }

    private static void reject(HttpServletResponse res, int status, String code, String title, String detail) throws IOException {
        res.setStatus(status);
        res.setContentType("application/problem+json");
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write("{\"type\":\"https://cartati/errors/" + code.toLowerCase().replace('_', '-')
            + "\",\"title\":\"" + title + "\",\"status\":" + status + ",\"detail\":\"" + detail + "\",\"code\":\"" + code + "\"}");
    }
}
