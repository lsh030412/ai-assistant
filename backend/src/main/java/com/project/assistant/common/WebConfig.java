package com.project.assistant.common;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

	/** React 개발 서버(Vite 기본값)만 허용한다. */
	private static final String DEV_SERVER_ORIGIN = "http://localhost:5173";

	@Override
	public void addCorsMappings(CorsRegistry registry) {
		registry.addMapping("/api/**")
			.allowedOrigins(DEV_SERVER_ORIGIN)
			.allowedMethods("GET", "POST", "PUT", "DELETE");
	}

}
