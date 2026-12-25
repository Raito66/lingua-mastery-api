package com.linguamastery.api;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationTest extends IntegrationTest {

    @Autowired
    private Flyway flyway;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("Flyway 建出來的資料表和程式的 Entity 一致，包含索引和約束；改 Entity 時忘了加 migration 會在這裡失敗")
    void migrationsMatchEntities() throws Exception {
        try (EmbeddedPostgres other = EmbeddedPostgres.builder().setLocaleConfig("locale", "C").start()) {
            // 讓 Hibernate 照 Entity 建一份來比對
            new SpringApplicationBuilder(LinguaMasteryApiApplication.class).run(
                    "--spring.datasource.url=" + other.getJdbcUrl("postgres", "postgres"),
                    "--spring.datasource.username=postgres", "--spring.datasource.password=",
                    "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=create", "--server.port=0",
                    "--jwt.secret=test-only-secret-0123456789-0123456789", "--resend.api-key=re_test",
                    "--app.mail.from=test@example.test").close();

            List<String> expected = schema(new JdbcTemplate(other.getPostgresDatabase()));
            assertThat(expected).hasSizeGreaterThan(50);
            assertThat(schema(jdbc)).containsExactlyElementsOf(expected);
        }
    }

    @Test
    @DisplayName("已經有資料的舊資料庫（正式站）改用 Flyway 時，資料不變，也不會重建資料表")
    void existingDatabaseIsKept() throws Exception {
        try (EmbeddedPostgres old = EmbeddedPostgres.builder().setLocaleConfig("locale", "C").start()) {
            DataSource dataSource = old.getPostgresDatabase();
            try (Connection connection = dataSource.getConnection()) {
                ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V1__create_tables.sql"));
            }
            JdbcTemplate oldJdbc = new JdbcTemplate(dataSource);
            oldJdbc.update("insert into users (email, password, email_verified, created_at) values ('a@example.test', 'x', true, now())");

            Flyway.configure().configuration(flyway.getConfiguration()).dataSource(dataSource).load().migrate();

            assertThat(oldJdbc.queryForObject("select count(*) from users", Integer.class)).isEqualTo(1);
            assertThat(oldJdbc.queryForList("select type from flyway_schema_history where version = '1'", String.class))
                    .containsExactly("BASELINE");
        }
    }

    /** 所有欄位、約束和索引。不比約束名稱，因為 Hibernate 自動取的名稱會隨建立方式改變 */
    private static List<String> schema(JdbcTemplate jdbc) {
        return jdbc.queryForList("""
                select format('%s.%s %s %s %s', c.relname, a.attname, format_type(a.atttypid, a.atttypmod),
                              case when a.attnotnull then 'not null' end, a.attidentity)
                from pg_attribute a join pg_class c on c.oid = a.attrelid
                where c.relnamespace = 'public'::regnamespace and c.relkind = 'r' and a.attnum > 0 and not a.attisdropped
                  and c.relname <> 'flyway_schema_history'
                union all
                select format('%s %s', conrelid::regclass, pg_get_constraintdef(oid))
                from pg_constraint
                where connamespace = 'public'::regnamespace and conrelid::regclass::text <> 'flyway_schema_history'
                union all
                select indexdef from pg_indexes where schemaname = 'public' and tablename <> 'flyway_schema_history'
                  and indexname not in (select conname from pg_constraint)
                order by 1
                """, String.class);
    }
}
