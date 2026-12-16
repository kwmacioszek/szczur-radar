package pl.szczurradar.api.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.cli.MigrateCommand;

/**
 * The settings of the application's database sessions, as {@code application.properties} gives them to the driver:
 * the statements run without Postgres' JIT ({@code options} = {@code -c jit=off}), whose compiling added about 100 ms
 * to a search of the feed with a target condition (search-target-feed-cost).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = MigrateCommand.ENABLE_FLYWAY)
@Import(TestcontainersConfiguration.class)
class DatabaseSessionIT {

	@Autowired
	DataSource dataSource;

	@Test
	void theApplicationsConnectionsRunWithoutJit() {
		assertThat(new JdbcTemplate(dataSource).queryForObject("SHOW jit", String.class)).isEqualTo("off");
	}

}
