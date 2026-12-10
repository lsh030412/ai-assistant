package com.project.assistant.common;

import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.project.assistant.auth.CurrentUser;
import com.project.assistant.auth.Sessions;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Configuration
public class WebConfig implements WebMvcConfigurer {

	/** React 개발 서버(Vite 기본값)만 허용한다. */
	private static final String DEV_SERVER_ORIGIN = "http://localhost:5173";

	/** 로그인 없이 부를 수 있는 주소. 구글 연결의 callback은 구글에서 돌아오는 이동이라 쿠키가 오지 않는다. */
	private static final Set<String> OPEN_PATHS = Set.of("/api/health", "/api/auth/status", "/api/auth/setup",
			"/api/auth/login", "/api/auth/logout", "/api/gmail/callback", "/api/calendar/google/callback");

	private final Sessions sessions;

	private final boolean authRequired;

	public WebConfig(Sessions sessions, @Value("${app.auth.required}") boolean authRequired) {
		this.sessions = sessions;
		this.authRequired = authRequired;
	}

	@Override
	public void addCorsMappings(CorsRegistry registry) {
		registry.addMapping("/api/**")
			.allowedOrigins(DEV_SERVER_ORIGIN)
			.allowedMethods("GET", "POST", "PUT", "DELETE")
			// 로그인 쿠키를 주고받는다.
			.allowCredentials(true);
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		if (!authRequired) {
			return;
		}
		registry.addInterceptor(new HandlerInterceptor() {
			@Override
			public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
				if (!CorsUtils.isPreFlightRequest(request) && !OPEN_PATHS.contains(request.getRequestURI())) {
					CurrentUser.set(sessions.require(request).id());
				}
				return true;
			}

			@Override
			public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
					Exception ex) {
				CurrentUser.clear();
			}
		}).addPathPatterns("/api/**");
	}

}
