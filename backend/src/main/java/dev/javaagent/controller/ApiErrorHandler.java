package dev.javaagent.controller;

import com.google.gson.JsonParseException;
import dev.javaagent.common.ApiException;
import dev.javaagent.common.JsonSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Collections;
import java.util.Map;

@RestControllerAdvice
public class ApiErrorHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiErrorHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, String>> requestError(ApiException error) {
        return error(error.status, error.getMessage());
    }

    @ExceptionHandler({JsonParseException.class, NumberFormatException.class})
    public ResponseEntity<Map<String, String>> invalidJson() {
        return error(400, "JSON 请求数据无效。");
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> uploadLimit() {
        return error(413, "文件大小上限为 10 MB。");
    }

    @ExceptionHandler(JsonSupport.BodyTooLarge.class)
    public ResponseEntity<Map<String, String>> bodyLimit() {
        return error(413, "请求内容过长。");
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> databaseError(DataAccessException failure) {
        LOG.warn("数据库操作失败：{}", failure.getClass().getSimpleName());
        return error(503, "MySQL 暂时无法处理请求，请查看后端日志。");
    }

    @ExceptionHandler(TaskRejectedException.class)
    public ResponseEntity<Map<String, String>> streamBusy() {
        return error(503, "正在处理的问答请求较多，请稍后再试。");
    }

    private ResponseEntity<Map<String, String>> error(int status, String message) {
        return ResponseEntity.status(status).body(Collections.singletonMap("error", message));
    }
}
