package com.example.demo.common.response;

/** REST API 統一回應：code 為業務碼、message 為可公開訊息、data 為原本的回傳資料。 */
public record ApiResponse<T>(int code, String message, T data) { }
