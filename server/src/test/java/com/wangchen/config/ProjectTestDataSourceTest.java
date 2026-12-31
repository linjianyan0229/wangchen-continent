package com.wangchen.config;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ProjectTestDataSourceTest {
    @Test
    void mapsEncodedUserInfoWithoutPassingSecretsOrOptionsToJdbc() {
        var properties =
                ProjectTestDataSource.parse(
                        "postgresql://wangcheng_app:%40+%3A%2F%25@panel-pg:5432/wangcheng_test?application_name=probe");
        assertThat(properties)
                .containsEntry("spring.datasource.password", "@+:/%")
                .containsEntry("spring.datasource.username", "wangcheng_app")
                .containsEntry(
                        "spring.datasource.url",
                        "jdbc:postgresql://panel-pg:5432/wangcheng_test");
        var hyphenated =
                ProjectTestDataSource.parse(
                        "postgres://wangcheng_test:secret@panel-pg/wangcheng-test");
        assertThat(hyphenated)
                .containsEntry("spring.datasource.username", "wangcheng_test")
                .containsEntry(
                        "spring.datasource.url",
                        "jdbc:postgresql://panel-pg:5432/wangcheng-test");
    }

    @Test
    void rejectsWrongTargetAndNeverEchoesMalformedUrl() {
        for (String bad :
                new String[] {
                    null,
                    "invalid input",
                    "postgres://wangcheng_app:%XX@panel-pg/wangcheng_test",
                    "postgres://wangcheng_app:sample@other/wangcheng_test",
                    "postgres://project_test:sample@panel-postgresql:5432/project_test",
                    "postgres://project_test:sample@panel-pg:5432/project_test",
                    "postgres://wangcheng_app:sample@panel-pg:5432/postgres",
                    "postgres://wangcheng_app:sample@panel-pg:5432/wangcheng_test#frag"
                })
            assertThatThrownBy(() -> ProjectTestDataSource.parse(bad))
                    .hasMessage("Invalid wangcheng-test DATABASE_URL")
                    .hasNoCause();
    }
}
