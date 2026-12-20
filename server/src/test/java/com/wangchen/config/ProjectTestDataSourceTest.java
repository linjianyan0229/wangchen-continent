package com.wangchen.config;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ProjectTestDataSourceTest {
    @Test
    void mapsEncodedUserInfoWithoutPassingSecretsOrOptionsToJdbc() {
        var properties =
                ProjectTestDataSource.parse(
                        "postgresql://project_test:%40+%3A%2F%25@panel-postgresql:5432/project_test?application_name=probe");
        assertThat(properties)
                .containsEntry("spring.datasource.password", "@+:/%")
                .containsEntry("spring.datasource.username", "project_test")
                .containsEntry(
                        "spring.datasource.url",
                        "jdbc:postgresql://panel-postgresql:5432/project_test");
    }

    @Test
    void rejectsWrongTargetAndNeverEchoesMalformedUrl() {
        for (String bad :
                new String[] {
                    null,
                    "invalid input",
                    "postgres://project_test:%XX@panel-postgresql/project_test",
                    "postgres://project_test:sample@other/project_test"
                })
            assertThatThrownBy(() -> ProjectTestDataSource.parse(bad))
                    .hasMessage("Invalid project_test DATABASE_URL")
                    .hasNoCause();
    }
}
