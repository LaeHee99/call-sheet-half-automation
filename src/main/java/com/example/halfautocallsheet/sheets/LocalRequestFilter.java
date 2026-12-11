package com.example.halfautocallsheet.sheets;

import java.io.IOException;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
final class LocalRequestFilter extends OncePerRequestFilter {

    private static final Pattern LOOPBACK_HOST = Pattern.compile("(?:127[.]0[.]0[.]1|localhost)(?::[0-9]+)?",
            Pattern.CASE_INSENSITIVE);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String host = request.getHeader("Host");
        String origin = request.getHeader("Origin");
        // 로컬 서비스는 다른 사이트에서 브라우저를 통해 보내는 등록 요청을 받지 않는다.
        if (!LOOPBACK_HOST.matcher(request.getServerName()).matches()
                || (host != null && !LOOPBACK_HOST.matcher(host).matches())
                || ("POST".equals(request.getMethod()) && origin != null
                    && !origin.equalsIgnoreCase(request.getScheme() + "://" + host))) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        chain.doFilter(request, response);
    }
}
