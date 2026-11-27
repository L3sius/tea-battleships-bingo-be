package com.teaclan.battleships;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BattleshipsApplication {
	public static void main(String[] args) throws IOException {
		// SQLite creates the database file but not its folder.
		String db = System.getenv().getOrDefault("DATABASE_PATH", "data/battleships.db");
		Path parent = Path.of(db).toAbsolutePath().getParent();
		Files.createDirectories(parent);
		SpringApplication.run(BattleshipsApplication.class, args);
	}
}
