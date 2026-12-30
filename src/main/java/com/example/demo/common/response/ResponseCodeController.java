package com.example.demo.common.response;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 前端可取得業務碼目錄，避免自行猜測各數字的意義。 */
@RestController
@RequestMapping("/api/response-codes")
public class ResponseCodeController {
    private final ResponseCodes responseCodes;

    public ResponseCodeController(ResponseCodes responseCodes) {
        this.responseCodes = responseCodes;
    }

    @GetMapping
    public ApiResponse<List<ResponseCodes.Definition>> list() {
        return responseCodes.success(responseCodes.definitions());
    }
}
