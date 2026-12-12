package com.wangchen.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {
    @Bean
    public OpenAPI gameOpenApi() {
        return new OpenAPI().info(new Info().title("望尘大陆 API").version("0.1.2")
                .description("修仙冒险、战斗、天骄榜、聊天与管理接口。先登录，复制 tokenValue 到 Authorize 的 satoken 字段。"))
                .components(new Components().addSecuritySchemes("satoken", new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("satoken")))
                .addSecurityItem(new SecurityRequirement().addList("satoken"));
    }
}
