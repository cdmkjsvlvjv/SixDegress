package com.sixdegrees.sdk.result;

import com.sixdegrees.sdk.enums.ResultCode;
import lombok.Getter;

@Getter
public class Result<T> {

    private final int code;
    private final T data;
    private final String message;

    private Result(int code, T data, String message) {
        this.code = code;
        this.data = data;
        this.message = message;
    }

    public static <T> Result<T> success(T data) {
        return new Result<T>(
                ResultCode.SUCCESS.getCode(),
                data,
                ResultCode.SUCCESS.getMessage()
        );
    }

    public static <T> Result<T> error(ResultCode resultCode) {
        return new Result<T>(
                resultCode.getCode(),
                null,
                resultCode.getMessage()
        );
    }

    public static <T> Result<T> error(ResultCode resultCode, T data) {
        return new Result<T>(
                resultCode.getCode(),
                data,
                resultCode.getMessage()
        );
    }

    public static <T> Result<T> error(ResultCode resultCode, String message, T data) {
        return new Result<T>(
                resultCode.getCode(),
                data,
                message
        );
    }
}
