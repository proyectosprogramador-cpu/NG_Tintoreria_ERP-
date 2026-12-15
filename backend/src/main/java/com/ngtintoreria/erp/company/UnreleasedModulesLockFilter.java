package com.ngtintoreria.erp.company;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Fail-closed defense: publishing V32–V40 does not mean accepting real money
 * or HR records. A future release needs separately reviewed activation gates,
 * which must check company context and authorization on the server.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 50)
public class UnreleasedModulesLockFilter extends OncePerRequestFilter {
    static boolean blockedPath(String path){
        if(path==null)return false;
        return path.equals("/api/finance")||path.startsWith("/api/finance/")
            ||path.equals("/api/hr")||path.startsWith("/api/hr/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,
                                    FilterChain chain)
            throws ServletException, IOException {
        if(!"OPTIONS".equalsIgnoreCase(request.getMethod())
                &&blockedPath(request.getRequestURI().substring(request.getContextPath().length()))){
            response.setStatus(423);
            response.setCharacterEncoding("UTF-8");
            response.setContentType("application/json");
            response.setHeader("Cache-Control","no-store");
            response.getWriter().write(
                "{\"message\":\"Módulo en revisión: se requiere habilitación empresarial en el servidor. No se registró ninguna operación.\",\"moduleStatus\":\"LOCKED\"}");
            return;
        }
        chain.doFilter(request,response);
    }
}
