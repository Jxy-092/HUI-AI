package dev.javaagent.config;

import dev.javaagent.common.ApiException;
import dev.javaagent.model.UserAccount;
import dev.javaagent.service.AuthService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

@Component
public class ApiInterceptor implements HandlerInterceptor {
    public static final String ACCOUNT = "agentAccount";
    private static final Set<String> PUBLIC_PATHS = new HashSet<>(Arrays.asList(
        "/api/config", "/api/auth/login", "/api/auth/register"));

    @Autowired
    private AppConfig config;

    @Autowired
    private AuthService auth;

    @Autowired
    private SessionCookies cookies;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        verifyOrigin(request);
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean publicShare = "GET".equals(request.getMethod()) && path.matches("/api/shares/[A-Za-z0-9_-]{43}");
        if (!PUBLIC_PATHS.contains(path) && !publicShare && request.getAttribute(ACCOUNT) == null) {
            UserAccount account = auth.current(cookies.read(request), request.getHeader("X-Assistant-Account"));
            request.setAttribute(ACCOUNT, account);
        }
        return true;
    }

    private void verifyOrigin(HttpServletRequest request) {
        String host = request.getHeader("Host");
        URI site = config.publicOrigin();
        String suffix = request.getLocalPort() == 80 ? "" : ":" + request.getLocalPort();
        boolean valid = site == null
            ? ("127.0.0.1" + suffix).equalsIgnoreCase(host) || ("localhost" + suffix).equalsIgnoreCase(host)
            : site.getAuthority().equalsIgnoreCase(host);
        if (!valid) throw new ApiException(403, "当前访问地址不在允许列表中。");
        String origin = request.getHeader("Origin");
        if (origin == null) return;
        String expected = site == null ? "http://" + host : site.toString();
        URI frontend = config.frontendOrigin();
        if (!expected.equalsIgnoreCase(origin) && (frontend == null || !frontend.toString().equalsIgnoreCase(origin))) {
            throw new ApiException(403, "禁止跨站访问。");
        }
    }
}
