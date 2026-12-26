package com.sixdegrees.sdk.exception;

public class UserAlreadyExistsException extends RuntimeException {

    public UserAlreadyExistsException(String userId) {
        super("用户ID已存在：" + userId);
    }
}
