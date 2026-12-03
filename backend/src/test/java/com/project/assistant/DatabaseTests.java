package com.project.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(FakeLlmConfig.class)
class DatabaseTests {

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void pgvectorIsUsableFromAppConnection() {
		Double distance = jdbc.queryForObject("SELECT '[1,2,3]'::vector <-> '[1,2,4]'::vector", Double.class);

		assertThat(distance).isEqualTo(1.0);
	}

}
