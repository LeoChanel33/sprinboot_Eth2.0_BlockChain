package com.example.demo.common.response;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 標記 Controller 成功情境，由統一回應處理器讀取；HTTP status 仍使用 @ResponseStatus。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ResponseScenario {
    ResponseCode value();
}
