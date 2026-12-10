package dev.javaagent.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

@Component
public class SessionCookies {
    private static final String KEY = "java_agent_session";

    @Autowired
    private AppConfig config;

    public String read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if (KEY.equals(cookie.getName())) {
                return cookie.getValue().matches("[A-Za-z0-9_-]{43}") ? cookie.getValue() : null;
            }
        }
        return null;
    }

    public void write(HttpServletResponse response, String token, long maxAge) {
        ResponseCookie cookie = ResponseCookie.from(KEY, token)
            .httpOnly(true)
            .secure(config.publicOrigin() != null)
            .sameSite("Strict")
            .path("/")
            .maxAge(maxAge)
            .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
