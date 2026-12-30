package com.example.demo.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class AdminAccessConfiguration implements WebMvcConfigurer {
    private final AdminAuthorizationService authorization;

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                authorization.require(request.getHeader("Authorization"), request.getHeader("X-Admin-Account"),
                        request.getHeader("X-Admin-Level"), request.getHeader("X-Admin-Hash-Key"));
                response.setHeader("Cache-Control", "no-store");
                return true;
            }
        }).addPathPatterns("/eth/admin/api/clients/**", "/api/eth/admins", "/api/eth/admins/**", "/api/eth/clients", "/api/eth/clients/**");
    }
}
