package com.cloudtea.shared.api;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private final io.micrometer.core.instrument.MeterRegistry metrics;
    public ApiExceptionHandler(io.micrometer.core.instrument.MeterRegistry metrics){this.metrics=metrics;}

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, Object>> handleApi(ApiException ex, HttpServletRequest request) {
        if(request.getRequestURI().startsWith("/api/v1/merchant/workflows/")&&request.getRequestURI().endsWith("/review")&&ex.status()==HttpStatus.CONFLICT)
            metrics.counter("cloudtea.workflow.publish.conflicts","reason",ex.code()).increment();
        if(request.getRequestURI().startsWith("/api/v1/public/promotions/")&&ex.status()==HttpStatus.NOT_FOUND)
            metrics.counter("cloudtea.marketing.public.rejected","reason","NOT_AVAILABLE").increment();
        return response(ex.status(), ex.code(), ex.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        FieldError first = ex.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        String message = first == null ? "请求不符合接口契约" : first.getField() + ": " + first.getDefaultMessage();
        return response(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, Object>> handleUnreadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "请求 JSON 无法解析", request);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Map<String, Object>> handleNotFound(NoResourceFoundException ex, HttpServletRequest request) {
        return response(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "接口或资源不存在", request);
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Map<String,Object>> handleMethod(org.springframework.web.HttpRequestMethodNotSupportedException ex,HttpServletRequest request) {
        var result=response(HttpStatus.METHOD_NOT_ALLOWED,"METHOD_NOT_ALLOWED","当前接口不支持此请求方法",request);
        return ResponseEntity.status(result.getStatusCode()).headers(ex.getHeaders()).body(result.getBody());
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Map<String,Object>> handleMediaType(org.springframework.web.HttpMediaTypeNotSupportedException ex,HttpServletRequest request) {
        var result=response(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"UNSUPPORTED_MEDIA_TYPE","当前接口不支持这种内容格式",request);
        return ResponseEntity.status(result.getStatusCode()).headers(ex.getHeaders()).body(result.getBody());
    }

    @ExceptionHandler(org.springframework.web.bind.ServletRequestBindingException.class)
    // Map parameter/header/type errors to client errors rather than exposing a generic 500.
    ResponseEntity<Map<String,Object>> handleBinding(org.springframework.web.bind.ServletRequestBindingException ex,HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请求参数或必需请求头缺失",request);
    }

    @ExceptionHandler({org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.method.annotation.HandlerMethodValidationException.class,jakarta.validation.ConstraintViolationException.class})
    ResponseEntity<Map<String,Object>> handleParameters(Exception ex,HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请求参数不符合接口要求",request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex, HttpServletRequest request) {
        String traceId = traceId(request);
        Throwable root=ex;while(root.getCause()!=null&&root.getCause()!=root)root=root.getCause();
        log.error("Unhandled API exception, traceId={}, root={} ({})", traceId, root.getMessage(), root.getClass().getSimpleName());
        log.debug("Unhandled API stack, traceId={}",traceId,ex);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "服务暂时不可用，请稍后重试", traceId);
    }

    @ExceptionHandler(org.springframework.dao.TransientDataAccessException.class)
    ResponseEntity<Map<String,Object>> handleTransient(org.springframework.dao.TransientDataAccessException ex,HttpServletRequest request) {
        return response(HttpStatus.CONFLICT,"TRANSIENT_TRANSACTION_CONFLICT","并发操作冲突，请使用相同幂等键稍后重试",request);
    }

    private ResponseEntity<Map<String, Object>> response(HttpStatus status, String code, String message, HttpServletRequest request) {
        return response(status, code, message, traceId(request));
    }

    private ResponseEntity<Map<String, Object>> response(HttpStatus status, String code, String message, String traceId) {
        Map<String, Object> body = new LinkedHashMap<>();
        boolean retryable=status.is5xxServerError()||code.equals("TRANSIENT_TRANSACTION_CONFLICT");
        if(java.util.Set.of("WORKFLOW_DISABLED","MEDIA_RENDERER_UNAVAILABLE","MARKETING_SIGNING_UNAVAILABLE","MODEL_CONFIGURATION_ERROR").contains(code))retryable=false;
        body.put("error", Map.of("code", code, "message", message, "retryable", retryable));
        body.put("traceId", traceId);
        return ResponseEntity.status(status).body(body);
    }

    private String traceId(HttpServletRequest request) {
        String traceId = request.getHeader("X-Trace-Id");
        return traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
    }
}
