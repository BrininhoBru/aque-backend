package com.aque.asset;

import com.aque.BaseIntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// A V10 é um DELETE em dado de produção e já rodou no startup contra um schema vazio. Pra
// observá-la de verdade, cada teste sobe um banco descartável no mesmo container, migra até
// a V9, planta ativos (importado e manual) e só então aplica o resto das migrations.
class ReplaceB3ImportWithPluggyMigrationTest extends BaseIntegrationTest {

    @Autowired
    private PostgreSQLContainer<?> postgres;

    @Autowired
    private JdbcTemplate mainJdbcTemplate;

    private DriverManagerDataSource scratchDataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setupScratchDatabase() {
        String database = "v10_" + UUID.randomUUID().toString().replace("-", "");
        mainJdbcTemplate.execute("CREATE DATABASE " + database);

        String url = postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/" + database);
        scratchDataSource = new DriverManagerDataSource(url, postgres.getUsername(), postgres.getPassword());
        jdbc = new JdbcTemplate(scratchDataSource);

        flyway("9").migrate();
        jdbc.update("INSERT INTO assets (name, type, current_value, external_code) VALUES ('CDB FICTICIO', 'RENDA_FIXA', 100.00, 'CDB-0001')");
        jdbc.update("INSERT INTO assets (name, type, current_value) VALUES ('Apartamento ficticio', 'IMOVEL', 200.00)");

        flyway("latest").migrate();
    }

    @Test
    void migracaoV10_bancoComAtivosImportadosEManuais_esvaziaAssets() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM assets", Integer.class)).isZero();
    }

    @Test
    void migracaoV10_colunasDeAssets_trocaExternalCodePelasNovas() {
        List<String> columns = jdbc.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_name = 'assets'", String.class);

        assertThat(columns)
                .contains("source", "institution", "pluggy_item_id", "subtype", "quantity", "purchase_date", "value_date")
                .doesNotContain("external_code");
    }

    @Test
    void migracaoV10_tipoConta_eAceito() {
        jdbc.update("INSERT INTO assets (name, type, current_value, source) VALUES ('Conta ficticia', 'CONTA', 10.00, 'PLUGGY')");

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM assets WHERE type = 'CONTA'", Integer.class)).isEqualTo(1);
    }

    @Test
    void migracaoV10_sourceForaDoDominio_eRejeitado() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO assets (name, type, current_value, source) VALUES ('X', 'OUTRO', 10.00, 'B3')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void migracaoV10_tabelaPluggyConnections_existe() {
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'pluggy_connections'", Integer.class))
                .isEqualTo(1);
    }

    private Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(scratchDataSource)
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }
}
