package com.example.demo.common.response;

import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import java.util.List;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swagger 描述與實際 ResponseBodyAdvice 回傳格式同步，保留原資料型別於 data。 */
@Configuration(proxyBeanMethods = false)
public class ResponseOpenApiConfiguration {
    @Bean
    OperationCustomizer frontendResponseSchemas() {
        return (operation, method) -> {
            if (!method.getBeanType().getPackageName().startsWith("com.example.demo")) return operation;
            if (operation.getResponses() == null) return operation;
            operation.getResponses().forEach((status, response) -> {
                if (!status.startsWith("2")) return;
                Content content = response.getContent();
                Schema<?> original = content == null || content.isEmpty() ? null
                        : content.values().iterator().next().getSchema();
                // 已明確回傳 ApiResponse 的 Controller 無須再次包裝 schema。
                if (original != null && original.get$ref() != null
                        && original.get$ref().contains("/ApiResponse")) return;
                Schema<?> wrapped = new ObjectSchema()
                        .addProperty("code", new IntegerSchema().format("int32").description("業務回應碼；目錄見 /api/response-codes"))
                        .addProperty("message", new StringSchema().description("可公開的回應訊息"))
                        .addProperty("data", original == null ? new Schema<>().nullable(true) : original)
                        .required(List.of("code", "message", "data"));
                response.setContent(new Content().addMediaType("application/json", new MediaType().schema(wrapped)));
            });
            return operation;
        };
    }
}
