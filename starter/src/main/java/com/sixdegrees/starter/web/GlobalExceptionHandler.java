package com.sixdegrees.starter.web;

import com.sixdegrees.sdk.enums.ResultCode;
import com.sixdegrees.sdk.exception.PersonNotFoundException;
import com.sixdegrees.sdk.exception.UsernameAlreadyExistsException;
import com.sixdegrees.sdk.result.Result;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(PersonNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<Map<String, Object>> handleNotFound(PersonNotFoundException exception) {
        return Result.error(
                ResultCode.NOT_FOUND,
                exception.getMessage(),
                Collections.<String, Object>emptyMap()
        );
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Map<String, String>> handleValidation(MethodArgumentNotValidException exception) {
        Map<String, String> errors = new LinkedHashMap<String, String>();
        exception.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return Result.error(ResultCode.BAD_REQUEST, "请求参数校验失败", errors);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Map<String, Object>> handleBadRequest(IllegalArgumentException exception) {
        return Result.error(
                ResultCode.BAD_REQUEST,
                exception.getMessage(),
                Collections.<String, Object>emptyMap()
        );
    }

    @ExceptionHandler(UsernameAlreadyExistsException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Result<Map<String, Object>> handleUsernameConflict(UsernameAlreadyExistsException exception) {
        return Result.error(
                ResultCode.CONFLICT,
                exception.getMessage(),
                Collections.<String, Object>emptyMap()
        );
    }

    @ExceptionHandler(AuthenticationException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Map<String, Object>> handleAuthentication(AuthenticationException exception) {
        return Result.error(
                ResultCode.UNAUTHORIZED,
                "用户名或密码错误",
                Collections.<String, Object>emptyMap()
        );
    }
}
