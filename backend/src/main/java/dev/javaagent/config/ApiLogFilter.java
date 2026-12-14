package dev.javaagent.config;

import dev.javaagent.model.UserAccount;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import javax.servlet.AsyncEvent;
import javax.servlet.AsyncListener;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class ApiLogFilter extends OncePerRequestFilter {
    public static final String LOGIN_NAME = "agentLoginName";
    public static final String STREAM_RESULT = "agentStreamResult";
    private static final Logger API = LoggerFactory.getLogger("agent.api");
    private static final Logger AUTH = LoggerFactory.getLogger("agent.auth");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(request.getContextPath() + "/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        String traceId = UUID.randomUUID().toString();
        response.setHeader("X-Trace-Id", traceId);
        try (MDC.MDCCloseable ignored = MDC.putCloseable("traceId", traceId)) {
            try {
                chain.doFilter(request, response);
            } catch (ServletException | IOException | RuntimeException error) {
                record(request, response.isCommitted() ? response.getStatus() : 500, start, "EXCEPTION");
                throw error;
            }
            if (!request.isAsyncStarted()) {
                record(request, response.getStatus(), start, null);
                return;
            }

            // StreamingResponseBody writes on a worker thread after the initial dispatch returns.
            request.getAsyncContext().addListener(new AsyncListener() {
                private volatile String failure;

                @Override
                public void onComplete(AsyncEvent event) {
                    try (MDC.MDCCloseable scope = MDC.putCloseable("traceId", traceId)) {
                        record(request, response.getStatus(), start, failure);
                    }
                }

                @Override
                public void onTimeout(AsyncEvent event) {
                    failure = "TIMEOUT";
                }

                @Override
                public void onError(AsyncEvent event) {
                    failure = "STREAM_ERROR";
                }

                @Override
                public void onStartAsync(AsyncEvent event) {
                    event.getAsyncContext().addListener(this);
                }
            });
        }
    }

    private void record(HttpServletRequest request, int status, long start, String failure) {
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        UserAccount account = (UserAccount) request.getAttribute(ApiInterceptor.ACCOUNT);
        String user = account == null ? "-" : account.username;
        String ip = request.getRemoteAddr();
        // Use the route template so public share tokens and query parameters never enter the log.
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String route = pattern == null ? "unmapped" : pattern.toString();
        String result = failure == null ? (String) request.getAttribute(STREAM_RESULT) : failure;
        if (result == null) result = status >= 400 ? "FAILED" : "SUCCESS";

        if ("POST".equals(request.getMethod()) && ("/api/auth/login".equals(route)
                || "/api/auth/register".equals(route) || "/api/auth/logout".equals(route))) {
            String attempted = (String) request.getAttribute(LOGIN_NAME);
            String name = account == null && attempted != null ? attempted : user;
            if (status == 401 && "/api/auth/login".equals(route)) result = "INVALID_CREDENTIALS";
            AUTH.info("登录日志 action={} username={} ip={} status={} result={} durationMs={}",
                route.substring(route.lastIndexOf('/') + 1), name, ip, status, result, elapsed);
        }
        API.info("接口调用 method={} route={} user={} ip={} status={} result={} durationMs={}",
            request.getMethod(), route, user, ip, status, result, elapsed);
    }
}
