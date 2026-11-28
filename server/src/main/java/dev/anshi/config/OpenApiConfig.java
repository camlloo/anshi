package dev.anshi.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 文档：/v3/api-docs（机器可读）+ /swagger-ui.html（人看）。
 * 声明 Bearer JWT 安全方案，Swagger UI 右上角 Authorize 填 /auth/login 返回的 token 即可调试受保护接口。
 */
@Configuration
public class OpenApiConfig {

    private static final String SCHEME_NAME = "bearerAuth";

    @Bean
    public OpenAPI anshiOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("按时 AnShi API")
                        .description("长辈用药计划引擎 + 家庭协同监督。统一响应 {code, msg, data}，业务码见 docs/API.md。")
                        .version("v1"))
                .components(new Components().addSecuritySchemes(SCHEME_NAME,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(SCHEME_NAME));
    }
}
