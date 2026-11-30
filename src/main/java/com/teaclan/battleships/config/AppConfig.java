package com.teaclan.battleships.config;

import java.nio.file.Path;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.teaclan.battleships.crew.ItemSources;
import com.teaclan.battleships.dink.Ingest;
import com.teaclan.battleships.game.Rules;
import com.teaclan.battleships.notify.TeabotProperties;

@Configuration
@EnableScheduling
@EnableConfigurationProperties({ AppProperties.class, TeabotProperties.class })
public class AppConfig implements WebMvcConfigurer {
	private final AppProperties props;

	public AppConfig(AppProperties props) {
		this.props = props;
	}

	@Bean
	public Rules rules() {
		return EventConfig.rules(Path.of(props.configDir()));
	}

	@Bean
	public Ingest ingest() {
		return new Ingest(EventConfig.ingest(Path.of(props.configDir())));
	}

	@Bean
	public ItemSources itemSources() {
		return EventConfig.itemSources(Path.of(props.configDir()));
	}

	@Override
	public void addCorsMappings(CorsRegistry registry) {
		registry.addMapping("/**")
				.allowedOrigins(props.corsOrigins().toArray(String[]::new))
				.allowedMethods("GET", "POST", "PUT", "DELETE")
				.allowedHeaders("content-type", "x-team-code", "x-admin-code", "last-event-id");
	}
}
