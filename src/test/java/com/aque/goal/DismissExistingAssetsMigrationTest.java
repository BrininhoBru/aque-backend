package com.aque.goal;

import com.aque.BaseIntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Same approach as ReplaceB3ImportWithPluggyMigrationTest: a disposable database is migrated up
// to V12, seeded with assets and only then gets the remaining migrations.
class DismissExistingAssetsMigrationTest extends BaseIntegrationTest {

    @Autowired
    private PostgreSQLContainer<?> postgres;

    @Autowired
    private JdbcTemplate mainJdbcTemplate;

    @Test
    void migracaoV13_ativosExistentes_ficamDispensados() {
        String database = "v13_" + UUID.randomUUID().toString().replace("-", "");
        mainJdbcTemplate.execute("CREATE DATABASE " + database);
        String url = postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/" + database);
        var dataSource = new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword());
        var jdbc = new JdbcTemplate(dataSource);
        var flyway = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");

        flyway.target("12").load().migrate();
        UUID manualId = UUID.randomUUID();
        jdbc.update("INSERT INTO assets (id, name, type, current_value, source) VALUES (?, 'Apartamento ficticio', 'IMOVEL', 200.00, 'MANUAL')", manualId);
        String pluggy = "INSERT INTO assets (name, type, current_value, source, external_id) VALUES ('CDB FICTICIO', 'RENDA_FIXA', 100.00, 'PLUGGY', ?)";
        jdbc.update(pluggy, "inv-1");
        jdbc.update(pluggy, "inv-1");
        jdbc.update(pluggy, "inv-2");
        jdbc.update(pluggy, (Object) null);
        jdbc.update(pluggy, (Object) null);

        flyway.target("latest").load().migrate();

        List<Map<String, Object>> links = jdbc.queryForList("SELECT asset_key, goal_id FROM goal_links");
        assertThat(links).extracting(link -> link.get("asset_key"))
                .containsExactlyInAnyOrder(manualId.toString(), "inv-1", "inv-2");
        assertThat(links).extracting(link -> link.get("goal_id")).containsOnlyNulls();
    }
}
