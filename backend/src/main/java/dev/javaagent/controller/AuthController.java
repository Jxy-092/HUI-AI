package dev.javaagent.controller;

import com.google.gson.JsonObject;
import dev.javaagent.common.JsonSupport;
import dev.javaagent.config.ApiInterceptor;
import dev.javaagent.config.ApiLogFilter;
import dev.javaagent.config.SessionCookies;
import dev.javaagent.model.UserAccount;
import dev.javaagent.service.AuthService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    @Autowired
    private AuthService auth;

    @Autowired
    private SessionCookies cookies;

    @GetMapping("/me")
    public UserAccount current(@RequestAttribute(ApiInterceptor.ACCOUNT) UserAccount user) {
        return user;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserAccount register(HttpServletRequest request, HttpServletResponse response) throws IOException {
        AuthService.Login login = auth.register(cookies.read(request), loginBody(request));
        request.setAttribute(ApiInterceptor.ACCOUNT, login.account);
        cookies.write(response, login.token, login.maxAge);
        return login.account;
    }

    @PostMapping("/login")
    public UserAccount login(HttpServletRequest request, HttpServletResponse response) throws IOException {
        AuthService.Login login = auth.login(cookies.read(request), loginBody(request));
        request.setAttribute(ApiInterceptor.ACCOUNT, login.account);
        cookies.write(response, login.token, login.maxAge);
        return login.account;
    }

    private JsonObject loginBody(HttpServletRequest request) throws IOException {
        JsonObject body = ApiBodies.read(request, ApiBodies.STANDARD_LIMIT);
        String name = JsonSupport.string(body, "username").trim().toLowerCase(Locale.ROOT);
        if (name.matches("[a-z0-9_]{3,32}")) request.setAttribute(ApiLogFilter.LOGIN_NAME, name);
        return body;
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest request, HttpServletResponse response) throws IOException {
        ApiBodies.read(request, ApiBodies.STANDARD_LIMIT);
        auth.logout(cookies.read(request));
        cookies.write(response, "", 0);
        return Collections.emptyMap();
    }
}
